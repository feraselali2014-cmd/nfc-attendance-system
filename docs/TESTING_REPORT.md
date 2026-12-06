# Testing Report

Date of test run: 6 December 2026. This report separates the test levels required by the specification and states plainly what has and has not been executed. Raw output is in `docs/test-evidence/`.

## Summary

| Level | Tool | Executed | Result |
|---|---|---|---|
| Database tests (business rules in SQL) | PostgreSQL 16.15 + `supabase/tests/run_tests.sh` | Yes | **133 of 133 assertions passed** (7 files) |
| Backend security tests (RLS, privileges, roles) | Same suite, file `70_security_rls.sql` | Yes | **27 of 27 passed** (included in the 133) |
| Unit tests: shared Android business rules (`android/core`) | JUnit 4 (locally on JVM 21 and again in CI on JDK 17) | Yes | **27 of 27 passed** |
| Unit tests: web dashboard (time handling, reports, CSV) | Vitest, run with `TZ=America/New_York` to prove zone independence | Yes | **16 of 16 passed** |
| Web production build | `tsc -b && vite build` | Yes | **Succeeded** |
| Android integration tests (Room + SyncQueue + sync against a fake Supabase server) | Robolectric (Android 14 / API 34 runtime) + MockWebServer, `OfflineSyncTest` | Yes (GitHub Actions) | **10 of 10 passed** |
| Android APK build | Gradle 8.11.1 / AGP 8.7.3, compileSdk 35 | Yes (GitHub Actions) | **Debug APK and unsigned release APK built** |
| Android emulator tests | - | **No** | The emulator has no NFC hardware; the UI was not run on an emulator |
| Physical NFC hardware tests (S23 Ultra + NTAG215) | - | **No** | No device or tags available. Checklist below |
| End-to-end against a live Supabase project | - | **No** | No Supabase project was created (client-owned). Checklist below |

### Android build

The development environment could not reach Google's Maven repository, so the Android app was compiled, tested and packaged by the CI pipeline (`.github/workflows/ci.yml`) on GitHub Actions. The APK in the delivery is the debug APK produced by that run (see "CI run" below). It has not been installed on a device.

## Coverage of the required scenarios

| # | Scenario | Database test | Kotlin test | Web test |
|---|---|---|---|---|
| 1 | First scan registers CHECK_IN | 10 | core, Robolectric | |
| 2 | Second scan before 5 minutes ignored | 10 (4m59s) | core, Robolectric | |
| 3 | Exactly 5 minutes registers CHECK_OUT | 10 | core | |
| 4 | After 5 minutes registers CHECK_OUT | 10 | core | |
| 5 | Scan after check-out starts new session | 10 | core | |
| 6 | Multiple sessions in one day; configurable interval | 10 | core, Robolectric (pulled setting) | reports |
| 7 | Duplicate scan handling (same event ID) | 10, 50 | Robolectric | |
| 8 | Prevention of multiple open sessions | 10 (constraint + API) | core | |
| 9 | Unknown tag rejection | 10, 20 | Robolectric | |
| 10 | Employee activation | 20 | | |
| 11 | Employee deactivation | 20 | | |
| 12 | Automatic reactivation via assigned tag | 20 | Robolectric | |
| 13 | Preservation of history (delete blocked even for the owner) | 20 | | |
| 14 | Read-only verification | 30 | core, Robolectric | |
| 15 | Verification does not modify records (row counts and STABLE function) | 30 | Robolectric | |
| 16 | Multiple daily sessions displayed | 30 | core | |
| 17 | Detect incomplete session (not before limit, idempotent) | 40 | core, Robolectric | |
| 18 | Exact English note | 40 | core, Robolectric | reports |
| 19 | No invented check-out / no false CHECK_OUT event | 40 | core | reports |
| 20 | Incomplete sessions in reports | 40 (view) | | reports |
| 21 | Correction history (who, when, old, new, reason) | 40 | | |
| 22 | Original note preserved, note cannot be edited | 40 | | reports |
| 23 | Administrator check-in | 50 | Robolectric | |
| 24 | Administrator check-out | 50 | Robolectric | |
| 25 | Duplicate and invalid operation prevention | 50 | core, Robolectric | |
| 26 | Offline registration | | Robolectric | |
| 27 | Pending SyncQueue operations | | Robolectric | |
| 28 | Automatic synchronisation after reconnection | | Robolectric (sync after network returns); WorkManager trigger: manual check | |
| 29 | Duplicate prevention during retry | 10, 50 | Robolectric | |
| 30 | Two-way synchronisation | | Robolectric (pull of dashboard changes) | |
| 31 | Conflict handling (out of order, different server result) | 10 | core, Robolectric | |
| 32 | Recovery from interrupted synchronisation | (idempotency) | Robolectric (lost response, same event ID) | |
| 33 | Europe/Amsterdam | 60 | core | time |
| 34 | DST transitions (60 and 120 minute sessions, 23/25 hour days) | 60 | core | time |
| 35 | Midnight | 60 | core | time |

Robolectric column: `android/app/src/test/.../OfflineSyncTest.kt`, executed in CI (10 of 10 passed). Robolectric runs real Room/SQLite and Android framework code on the JVM, but it is not an emulator or a physical device.

## Physical NFC hardware test checklist (to be performed by the client)

Prerequisites: backend set up, at least two employees with assigned NTAG215 tags, the APK installed on the Samsung Galaxy S23 Ultra, NFC on, signed in.

| # | Step | Expected result | Pass/Fail |
|---|---|---|---|
| H1 | Start NFC Scanning, hold tag A to the back of the phone | "Checked in", name, HH:mm, rising sound, closes after about 4 s | |
| H2 | Hold tag A again within 5 minutes | "Scan ignored", explanation, single tone, nothing in the dashboard | |
| H3 | Hold tag A for 5 seconds without moving | Only one result (debounce) | |
| H4 | After 5 minutes, hold tag A | "Checked out", falling sound | |
| H5 | Hold a new, unassigned tag | "Unknown NFC tag", buzz; dashboard NFC Tags shows the UID | |
| H6 | Check Attendance Status, scan tag A | Today's sessions; dashboard shows no new records | |
| H7 | Airplane mode on, scan tag B twice (>5 min apart) | Both registered, "Pending sync" shows 2 | |
| H8 | Airplane mode off | Within a few minutes pending returns to 0; sessions appear in the dashboard with the original times | |
| H9 | Read 10 different stickers through the phone case | All read reliably within about 1 s | |
| H10 | Administrator: Register My Check-In, then My Check-Out after 5 min | Session with source "button" in the dashboard | |
| H11 | Employee Management: Assign tag to an employee by scanning | Tag UID shown in the dashboard Employees page | |
| H12 | Leave a check-in open for more than 16 hours | Session shown as Incomplete with the exact note | |

## Integration checklist against the live Supabase project

| # | Step | Expected |
|---|---|---|
| I1 | Run the verification queries in `SUPABASE_SETUP.md` section 10 | 6 settings, exact note, 0 tables without RLS |
| I2 | Sign in to the dashboard as administrator | Overview page loads |
| I3 | Sign in with an account without role | "Access denied" |
| I4 | Sign in on the phone with the DEVICE account | Home screen, employees downloaded |
| I5 | Add an employee in the dashboard, synchronise the phone | Employee appears on the phone |
| I6 | Scan on the phone | Overview updates within seconds (Realtime) |
| I7 | Change the interval in Settings to 2 minutes, synchronise the phone | Check-out possible after 2 minutes |
| I8 | Correct an incomplete session | Corrected status, correction history, audit entry, note kept |
| I9 | Export each report type as CSV and XLSX | Files open in Excel with correct HH:mm times |
| I10 | Deactivate an employee, then scan their tag | Employee reactivated, audit entry, check-in recorded |

## Web dashboard browser checklist

W1 login, W2 overview totals, W3 employee add/edit/search/filter, W4 status changes, W5 tag assign/replace/unassign, W6 attendance filters and tabs, W7 corrections and history, W8 reports and exports, W9 settings validation (e.g. interval 0 is rejected), W10 audit log filters. Test in current Chrome and Edge on Windows 11.

## How to run the automated tests yourself

```bash
# Database (needs a local PostgreSQL 15+ superuser connection)
PGHOST=localhost PGUSER=postgres PGPASSWORD=... bash supabase/tests/run_tests.sh

# Web
cd web && npm ci && npm test && npm run build

# Android (Windows: gradlew.bat)
cd android && ./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug
```

## CI run

GitHub Actions run of 6 December 2026, source commit `75a688f`, all three jobs successful:

| Job | Result |
|---|---|
| Database tests (PostgreSQL 16 service container) | Passed: 133 assertions |
| Web dashboard: `npm ci`, Vitest, production build | Passed: 16 tests, build succeeded |
| Android: `:core:test :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease` | Passed: core 27 tests, app 10 tests; `app-debug.apk` (18.2 MB) and `app-release-unsigned.apk` built |

JUnit XML results of this run are in `docs/test-evidence/ci/`. The first CI run failed in a setup step (installing extra Android SDK packages); this was fixed by using the runner's preinstalled SDK, without changing any application code.
