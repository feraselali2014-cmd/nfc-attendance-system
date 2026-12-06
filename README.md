# NFC Attendance Management System

An offline-first employee attendance system based on NFC tags, consisting of:

| Component | Technology | Folder |
|---|---|---|
| Android attendance application | Kotlin, Jetpack Compose, Room, Android NFC Reader Mode, WorkManager | `android/` |
| Central backend and database | Supabase (PostgreSQL, Auth, Row Level Security, Realtime) | `supabase/` |
| Web administration dashboard | React, TypeScript, Vite, Supabase JS client | `web/` |

The Android phone (target device: Samsung Galaxy S23 Ultra) registers attendance by reading the UID of NTAG215 tags. It keeps working without internet and synchronises automatically when the connection returns. Administrators manage employees, tags, attendance corrections, reports and settings in the web dashboard (Chrome or Microsoft Edge on Windows 11). The phone and the computer do not need to be on the same network: both talk to Supabase over the internet.

## Key rules (implemented in the database and mirrored in the app)

- First scan: `CHECK_IN`. Next scan by the same employee: ignored if fewer than 5 minutes (configurable) have passed since the check-in, otherwise `CHECK_OUT`. The next scan after a check-out starts a new session. Several sessions per day are supported; two open sessions for one employee are impossible (database constraint).
- Unknown or unassigned tags never create employees or attendance records. They raise a warning for administrators.
- A temporarily inactive employee who scans their assigned tag is reactivated automatically (audited) and checked in.
- An open session with no check-out after 16 hours (configurable) is flagged **Incomplete** with the note "Clock-out was not recorded using the NFC system." No check-out time is ever invented. Administrators enter the confirmed time or resolve it; every correction stores who, when, the old and new values and a reason.
- "Check Attendance Status" is strictly read-only.
- Administrators register their own attendance with "Register My Check-In" and "Register My Check-Out".
- History is never deleted (database triggers block deletes). Every administrative action is audited.

## Repository layout

```
android/            Android Studio project (modules: app, core)
  core/             Shared attendance rules in plain Kotlin + unit tests
  app/              Compose UI, Room, NFC, synchronisation + Robolectric tests
supabase/
  migrations/       SQL migrations (schema, business rules, security)
  optional/         Optional pg_cron job for scheduled incomplete-session detection
  tests/            Database test suite (133 assertions) and runner script
web/                React + TypeScript administration dashboard
docs/               Architecture, database, setup, deployment, user guide, test report
.github/workflows/  CI pipeline: database tests, web build and tests, Android tests and APK
.env.example        Configuration template (placeholders only)
```

## Getting started

1. **Backend:** follow [docs/SUPABASE_SETUP.md](docs/SUPABASE_SETUP.md) to create a Supabase project, run the migrations and create the first administrator.
2. **Dashboard:** follow [docs/WEB_DEPLOYMENT.md](docs/WEB_DEPLOYMENT.md) to run it locally or deploy it to Vercel or any static host.
3. **Android:** install the provided APK or build it as described in [docs/ANDROID_BUILD.md](docs/ANDROID_BUILD.md). On first start, enter the Supabase URL and anon key and sign in.
4. **Daily use:** see the [User Guide](docs/USER_GUIDE.md).

## Documentation

- [Architecture](docs/ARCHITECTURE.md), including synchronisation, conflict handling and security boundaries
- [Database](docs/DATABASE.md)
- [Supabase setup](docs/SUPABASE_SETUP.md)
- [Android build and installation](docs/ANDROID_BUILD.md)
- [Web deployment](docs/WEB_DEPLOYMENT.md)
- [User guide](docs/USER_GUIDE.md)
- [Testing report](docs/TESTING_REPORT.md), including the physical NFC test checklist
- [Known limitations and untested features](docs/KNOWN_LIMITATIONS.md)

## Security in one paragraph

Clients use only the public anon key. All tables have Row Level Security; clients can read data according to their role but cannot write to any table directly. Every change goes through validated, audited database functions. The service-role key is never used by this system. NFC tag UIDs identify tags but are not proof of identity because UIDs can be cloned; see the architecture document for how stronger authentication can be added later.
