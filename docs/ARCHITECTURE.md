# Technical Architecture

## 1. Overview

```
 +---------------------------+            HTTPS (internet)            +-----------------------------+
 | Android app (S23 Ultra)   |  ---- RPC: submit_scan, ... --------> |  Supabase                   |
 |  Compose UI               |  <--- REST: employees, tags, ... ---- |   PostgreSQL + RLS          |
 |  NFC Reader Mode          |                                       |   SECURITY DEFINER functions|
 |  Room (offline data)      |                                       |   Auth (email + password)   |
 |  SyncQueue + WorkManager  |                                       |   Realtime                  |
 +---------------------------+                                       +-----------------------------+
                                                                                  ^
                                                                                  | HTTPS + WebSocket
                                                                     +-----------------------------+
                                                                     | Web dashboard (React + TS)  |
                                                                     |  Chrome / Edge, Windows 11  |
                                                                     +-----------------------------+
```

- **Supabase is the single source of truth.** The attendance state machine runs in the database (`public._apply_attendance`). Clients cannot write to tables directly; they call functions that validate, apply and audit each operation.
- **The Android app is offline-first.** It runs an identical copy of the rules (module `android/core`) against its Room database so attendance can be registered without internet, then replays the operations to the server.
- **The dashboard is a static single-page application.** It reads through RLS-protected queries and changes data only through the same database functions. Realtime subscriptions refresh the overview, attendance and tag pages when data changes.

## 2. Components

### 2.1 Android application (`android/`)

| Layer | Package / file | Responsibility |
|---|---|---|
| Business rules | `core/.../AttendanceRules.kt`, `AttendanceStatusReport.kt`, `SyncReconciler.kt`, `TimeFormatting.kt`, `TagUid.kt` | Pure Kotlin, no Android dependency. Unit tested on the JVM. |
| UI | `app/.../ui` | Jetpack Compose screens and `MainViewModel` |
| NFC | `app/.../nfc/NfcReader.kt` | Android NFC Reader Mode (NFC-A/B/F/V, NDEF check skipped, platform sounds off). Reads only the UID. A 2-second debounce stops a tag that is held still from being read repeatedly. |
| Local data | `app/.../data/local` | Room: employees, tags, sessions, notes, settings, `sync_queue`, `sync_state` |
| Remote | `app/.../data/remote` | OkHttp client for Supabase Auth (GoTrue) and PostgREST. Tokens stored in EncryptedSharedPreferences. |
| Repositories | `app/.../data/repository` | `AttendanceRepository` (offline registration, verification), `SyncRepository` (push/pull), `AdminRepository` (sign-in, employee management) |
| Background work | `app/.../sync` | `SyncWorker` (WorkManager) and `ConnectivityObserver` |
| Feedback | `app/.../feedback/SoundPlayer.kt` | Distinct generated sounds for check-in, check-out, ignored and error |
| Dependency injection | `AppContainer.kt` | Manual DI container created by `AttendanceApp` |

### 2.2 Backend (`supabase/migrations`)

- `20261206000100_schema.sql`: types, tables, constraints, indexes, triggers that block deletes and protect immutable records.
- `20261206000200_functions.sql`: the attendance state machine, RPC functions for devices and administrators, role helpers.
- `20261206000300_security.sql`: RLS policies, privileges, reporting view `v_attendance_report`, Realtime publication.

### 2.3 Web dashboard (`web/`)

React 18 + TypeScript + Vite. Pages: Overview, Employees (+ detail), Attendance, Reports, NFC Tags, Settings, Audit Log, Users. Report calculations live in `src/lib/reports.ts` and time handling in `src/lib/time.ts`, both unit tested. Exports: CSV (UTF-8 with BOM, formula-injection safe) and XLSX (ExcelJS).

## 3. Attendance business rules

The rules are defined once in SQL (`_apply_attendance`) and mirrored in Kotlin (`AttendanceRules.decide`). Both are covered by tests with the same scenario numbers as the specification.

| Situation | Result |
|---|---|
| No open session | `CHECK_IN`, new session `OPEN` |
| Open session, scan < interval after check-in (default 5 min) | `IGNORED_TOO_SOON`, nothing recorded |
| Open session, scan >= interval | `CHECK_OUT`, session `COMPLETED` |
| Open session older than the incomplete limit (default 16 h) | Session flagged `INCOMPLETE` + automatic note, then the scan is a new `CHECK_IN` |
| Unknown / unassigned / retired tag | `UNKNOWN_TAG`, recorded in `unknown_tag_scans`, no attendance |
| Employee `TEMPORARILY_INACTIVE` | Reactivated (audited), then normal rules |
| Employee `ARCHIVED` | `EMPLOYEE_ARCHIVED`, no attendance, audited |
| Scan older than the employee's latest event | `REJECTED_OUT_OF_ORDER`, kept for review, not applied |
| Explicit check-in (admin button) while open | `REJECTED_INVALID` |
| Explicit check-out without open session | `REJECTED_INVALID` |

Database-level guarantees: a partial unique index allows only one `OPEN` session per employee; `attendance_events` has a unique (session, type) pair; check constraints keep status and check-out time consistent; history tables reject `DELETE`; events, corrections, submissions and audit rows reject `UPDATE`.

### 3.1 Missing check-out handling

1. A session is **open** while the employee may still be working.
2. When `incomplete_session_after_hours` (default 16) have passed since the check-in, the session becomes `INCOMPLETE`, `incomplete_flagged_at` is set, the note `Clock-out was not recorded using the NFC system.` is attached, and the event is audited. No `CHECK_OUT` event and no check-out time are created.
3. Detection runs (a) when the dashboard loads, (b) at every Android synchronisation, (c) when the employee scans again, (d) optionally every 15 minutes through pg_cron. All runs are idempotent.
4. Incomplete sessions count zero worked minutes and are listed on the Attendance page (tab "Incomplete"), in the Overview and in the "Incomplete sessions" report.
5. An administrator either enters the confirmed check-out (`admin_correct_session`, status `CORRECTED`) or resolves it without a time (`admin_resolve_without_checkout`, status `RESOLVED_NO_CHECKOUT`). Both store a row in `attendance_corrections` (who, when, old and new values, reason) and an audit entry. The automatic note is permanent and cannot be edited.

Choosing the limit: it must be longer than the longest legitimate shift. For night shifts of up to 12 hours, 16 hours leaves a safe margin. Increase it if longer shifts exist.

## 4. Offline-first operation and synchronisation

### 4.1 Registering offline

`AttendanceRepository.registerScan` performs, in one Room transaction:

1. Look up the tag and employee locally.
2. Apply the rules to the local sessions.
3. Write the session change (`pendingSync = true`).
4. Insert a `sync_queue` row with a new random UUID (the **event ID**), the operation type, timestamp, tag UID, proposed session ID and the local result.

Feedback (sound and screen) is given immediately, labelled "Saved on this device. It will be synchronised automatically." Ignored scans are not queued because they record nothing.

### 4.2 Synchronising

`SyncScheduler.requestSync` enqueues a unique WorkManager job with a `CONNECTED` network constraint, so it starts by itself as soon as the connection returns. A periodic job (every 15 minutes, configurable) and the "Synchronise now" button use the same code path. `SyncRepository.syncNow`:

1. **Push** pending operations in chronological order. Each call (`submit_scan`, `admin_self_attendance`) carries the event ID. The server first checks the `scan_submissions` ledger: an ID it has already processed returns the stored result with `duplicate: true`. A retry after a lost response therefore never creates a second record.
2. An operation is marked `CONFIRMED` only after the server's response is received and stored.
3. On a network error or HTTP 5xx/429 the push stops (preserving order), the operation stays `PENDING`, and WorkManager retries with exponential backoff.
4. A permanent rejection (for example a missing permission) marks the operation `FAILED`. It stays visible on the Synchronisation screen and can be retried. Operations are never deleted.
5. **Pull** changes since the last cursor (`updated_at`) for settings, employees, tags, sessions and notes, including changes made in the dashboard. Sessions with operations still pending are not overwritten until those operations are uploaded.

### 4.3 Conflict resolution (deterministic)

| Rule | Detail |
|---|---|
| Stable identifiers | Event IDs and session IDs are UUIDs generated on the device. The server adopts the proposed session ID, so local and server rows match. |
| Server authority | The server re-evaluates every operation with the same rules. Its result is final. |
| Different result | If the server result differs from the local one, `SyncReconciler` removes the device's optimistic session (if any), stores the server session, and marks the operation `CONFLICT` with an English explanation. Nothing is discarded silently. |
| Ordering | Operations are pushed oldest first. A scan older than the latest recorded event for that employee is not applied (`REJECTED_OUT_OF_ORDER`) but stays in `scan_submissions` for administrator review. |
| Local pending wins until uploaded | A pull never overwrites a session that still has pending operations. |
| Last-writer for master data | Employees, tags and settings are only changed through the server, so the server version always replaces the local copy. |

### 4.4 Interrupted synchronisation

Every step is idempotent: a crash after the server processed an operation but before the device stored the answer results in a retry that returns the stored result (`duplicate: true`). Pull cursors only advance after rows are stored.

## 5. Security boundaries

| Boundary | Measure |
|---|---|
| Authentication | Supabase Auth with email and password. Self-sign-up should be disabled (see setup guide). |
| Authorisation | `user_roles` table: `ADMIN` (dashboard and management) or `DEVICE` (attendance terminal). A user without a role sees nothing (RLS). |
| Table access | RLS on every table. Clients have `SELECT` only; `INSERT/UPDATE/DELETE` privileges are revoked. All writes go through `SECURITY DEFINER` functions that check the role first. |
| Internal functions | `_apply_attendance`, `_flag_session_incomplete`, `_audit` and similar are not executable by clients. No function is executable by `anon`. |
| Integrity | Constraints, partial unique indexes, immutable tables and delete-blocking triggers enforce the rules even for direct database access. |
| Secrets | Only the public anon key is used by clients. The service-role key is not used anywhere. Android tokens are stored with EncryptedSharedPreferences; Android backup of the database and preferences is disabled. |
| Audit | Every administrative and automatic action is written to the append-only `audit_logs`. |
| Data minimisation | Nothing is written to NFC tags. The tag only provides its factory UID. |

### 5.1 NFC UID limitations and the path to stronger authentication

An NTAG215 UID is a 7-byte serial number that is transmitted in clear text. Tags or emulators with a writable UID exist, so a UID can be cloned. In this system the UID **identifies** a tag; it does not **prove** that the real employee is present. Mitigations today: the device is operated in a supervised location, every scan is logged with device and time, and administrators see unknown and unusual scans.

Upgrade path without changing the data model:

1. Replace NTAG215 with NTAG 424 DNA tags, which generate a cryptographic SUN/SDM message (AES-128 CMAC) on every tap.
2. Add a nullable `auth_scheme` and key reference to `nfc_tags`.
3. Extend `submit_scan` with an optional `p_proof` parameter that is verified by a Supabase Edge Function (keys stored as Supabase secrets, never on the phone) before calling the attendance logic.
4. The rest of the system (sessions, sync, reports) stays unchanged because it already treats the tag lookup as a separate step.

## 6. Time handling

All timestamps are stored as `timestamptz` (UTC) with full precision. Display and day boundaries use the `timezone` setting (default `Europe/Amsterdam`) via PostgreSQL `AT TIME ZONE`, `java.time.ZoneId` and `Intl.DateTimeFormat`, which handle daylight saving time. A session belongs to the local date of its check-in, so a night shift crossing midnight is reported on the day it started. Durations are computed from UTC instants, so the DST change days are correct (23 or 25 hours).
