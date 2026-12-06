# Database Documentation

PostgreSQL schema in the `public` schema of a Supabase project. All migrations are in `supabase/migrations` and must be applied in file-name order.

## Entity overview

```
auth.users 1---0..1 user_roles 0..1---0..1 employees
employees 1---0..1 nfc_tags (current assignment)          nfc_tags 1---* tag_assignment_history *---1 employees
employees 1---* attendance_sessions 1---* attendance_events
                attendance_sessions 1---* attendance_notes
                attendance_sessions 1---* attendance_corrections
scan_submissions (ledger of every request, idempotency key = client event ID)
unknown_tag_scans, audit_logs, app_settings
```

## Tables

### employees
| Column | Type | Notes |
|---|---|---|
| id | uuid PK | Internal identifier |
| employee_code | text, unique | Employee ID shown to users, e.g. `EMP-001` (letters, digits, `-`, `_`; max 32) |
| full_name | text | 2 to 120 characters |
| status | `employee_status` | `ACTIVE`, `TEMPORARILY_INACTIVE`, `ARCHIVED` |
| notes | text | Administrative notes |
| status_changed_at, created_at (date added), updated_at (date last modified) | timestamptz | |
| version | integer | Incremented on each update |

Rows cannot be deleted (trigger). No fixed employee limit.

### user_roles
Links a Supabase Auth user to a role (`ADMIN` or `DEVICE`) and optionally to an employee (needed for "Register My Check-In").

### nfc_tags
| Column | Notes |
|---|---|
| uid | Normalised UID, uppercase hex without separators, 8 to 32 hex characters (NTAG215: 14) |
| employee_id, assigned_at | Current assignment (both null when unassigned) |
| retired | Retired tags are treated as unknown |

Partial unique index: one tag per employee. A UID can belong to only one employee.

### tag_assignment_history
Every assignment with `assigned_at/by` and `unassigned_at/by` plus `end_reason` (for example "Replaced by tag ..."). Not deletable.

### unknown_tag_scans
Scans of unknown, unassigned or retired tags (`id` = client event ID). `acknowledged` is set when an administrator reviews it or assigns the tag.

### attendance_sessions
| Column | Notes |
|---|---|
| status | `OPEN`, `COMPLETED`, `INCOMPLETE`, `CORRECTED`, `RESOLVED_NO_CHECKOUT` |
| check_in_at | Original check-in. Preserved, only changed by an audited correction |
| check_out_at | Recorded or administratively corrected check-out. Null for open, incomplete and resolved-without-check-out sessions |
| check_in_event_id, check_out_event_id | Link to `attendance_events` |
| check_in_source, check_out_source | `NFC`, `ADMIN_SELF`, `ADMIN_MANUAL` |
| incomplete_flagged_at | When the missing check-out was detected |
| resolved_at, resolved_by | Administrative resolution |

Constraints: check-out after check-in; status/check-out consistency; **unique partial index: one `OPEN` session per employee**.

### attendance_events
Immutable `CHECK_IN` / `CHECK_OUT` events. Primary key = client event ID. Unique (session_id, event_type). Stores tag UID, device ID, device information and the user who submitted it.

### scan_submissions
Ledger of every attendance request (also ignored and rejected ones) with its outcome and message. Primary key = client event ID, which makes `submit_scan`, `admin_self_attendance` and `admin_manual_attendance` idempotent.

### attendance_notes
`MISSING_CHECKOUT_AUTO` (exact text `Clock-out was not recorded using the NFC system.`, at most one per session, cannot be edited) and `ADMIN` notes.

### attendance_corrections
One row per correction: type, old/new status, old/new check-in and check-out, reason (required), administrator ID and email, time.

### audit_logs
Append-only: time, user, action, entity, English summary, JSON details. Updates and deletes are rejected.

### app_settings
| Key | Default | Meaning |
|---|---|---|
| min_checkout_interval_minutes | 5 | Minimum minutes between check-in and check-out (1 to 240) |
| incomplete_session_after_hours | 16 | Hours after which an open session is flagged incomplete (1 to 72) |
| timezone | Europe/Amsterdam | Display and day-boundary time zone (validated against `pg_timezone_names`) |
| sync_interval_minutes | 15 | Android background synchronisation interval (15 to 1440) |
| sync_history_days | 35 | Days of sessions kept on the Android device |
| feedback_dismiss_seconds | 4 | Duration of scan feedback on the phone |

## View

`v_attendance_report` (security invoker, so RLS applies): one row per session with local `work_date`, `worked_minutes` (only for `COMPLETED` and `CORRECTED`), `had_missing_checkout` and concatenated notes.

## Functions (RPC)

| Function | Caller | Purpose |
|---|---|---|
| `submit_scan(event_id, tag_uid, occurred_at, device_id, device_info, session_id)` | ADMIN, DEVICE | NFC scan; idempotent |
| `admin_self_attendance(event_id, action, occurred_at, ...)` | ADMIN | Register My Check-In / Check-Out |
| `admin_manual_attendance(event_id, employee_id, action, occurred_at, reason)` | ADMIN | Manual attendance for any employee |
| `get_attendance_status(tag_uid, day)` | ADMIN, DEVICE | Read-only status; declared `STABLE` so it cannot write |
| `detect_incomplete_sessions(now)` | ADMIN, DEVICE, pg_cron | Flag stale open sessions |
| `admin_correct_session`, `admin_resolve_without_checkout`, `admin_add_session_note` | ADMIN | Review incomplete sessions |
| `admin_save_employee`, `admin_set_employee_status` | ADMIN | Employee management |
| `admin_register_tag`, `admin_assign_tag`, `admin_unassign_tag`, `admin_set_tag_retired`, `admin_acknowledge_unknown_scan` | ADMIN | Tag management (assign also handles replacement) |
| `admin_update_setting` | ADMIN | Validated settings change |
| `grant_app_role`, `revoke_app_role`, `admin_list_users`, `whoami` | ADMIN / SQL editor | User and role management |

All functions are `SECURITY DEFINER` with a fixed `search_path`, check the caller's role first, raise English error messages and write audit entries.

## Row Level Security summary

| Table | SELECT | INSERT / UPDATE / DELETE |
|---|---|---|
| employees, nfc_tags, attendance_sessions, attendance_events, attendance_notes, attendance_corrections, app_settings, unknown_tag_scans | ADMIN, DEVICE | Functions only |
| tag_assignment_history, audit_logs | ADMIN | Functions only |
| scan_submissions | ADMIN, or the submitting user | Functions only |
| user_roles | Own row, or ADMIN | Functions only |

`anon` has no table or function privileges.

## Migrations and future changes

Add new migrations as new files with a later timestamp; never edit applied migrations. The Android Room database is at version 1 with schema export enabled (`android/app/schemas`); future Room changes must add explicit `Migration` objects (destructive migration is intentionally disabled to protect the SyncQueue).
