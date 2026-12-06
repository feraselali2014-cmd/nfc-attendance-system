# Known Limitations and Untested Features

This list is part of the delivery so that nothing is assumed to work without having been verified.

## Not tested (needs the client's environment)

| Item | Why it was not tested | How to test |
|---|---|---|
| Reading real NTAG215 tags on the Samsung Galaxy S23 Ultra | No physical phone or tags were available in the development environment. NFC Reader Mode cannot be exercised by the JVM tests, and the Android emulator has no NFC hardware. | Checklist H1 to H12 in `TESTING_REPORT.md` |
| Installation and UI on the real device | No device available | Install the APK and follow the checklist |
| Against a real Supabase project (Auth, PostgREST, Realtime) | No Supabase project was created on purpose (the client creates their own). The SQL was tested on PostgreSQL 16 with a minimal stand-in for the Supabase `auth` schema and roles. | Section 10 of `SUPABASE_SETUP.md`, then checklist I1 to I10 in `TESTING_REPORT.md` |
| Web dashboard in a browser against live data | Built and unit tested only; no live backend | Checklist W1 to W10 in `TESTING_REPORT.md` |
| WorkManager behaviour on the real device (Doze, Samsung battery optimisation) | Device-specific | Turn on airplane mode, scan, turn it off, confirm the pending count returns to 0 within a few minutes |
| Sound playback volume on the device | Device-specific | Scan with media volume at a normal level |

## Design limitations

1. **UID is not proof of identity.** NTAG215 UIDs can be cloned. See `ARCHITECTURE.md` section 5.1 for the upgrade path to NTAG 424 DNA.
2. **Employee management on the phone and in the dashboard requires internet.** Attendance registration works offline; adding employees, assigning tags, corrections and settings are validated online by the server.
3. **Offline knowledge is limited to the last synchronisation.** A tag assigned in the dashboard while the phone is offline is "unknown" to the phone until it synchronises. The scan is still queued and the server re-evaluates it when it is uploaded (it then becomes a valid check-in, shown as "Server result applied").
4. **Multiple attendance phones.** Supported, but if two phones are offline at the same time and the same employee scans on both, the later upload may be rejected as out of order or produce a different result than shown on the phone. Every such case is visible on the phone's synchronisation screen and in the server ledger; nothing is silently discarded. One phone per site is recommended.
5. **Device clock.** Times come from the phone clock. Keep automatic time on. Timestamps more than 10 minutes in the future are rejected by the server.
6. **Incomplete-session detection is time-based.** A session is flagged after the configured number of hours (default 16). Shifts longer than this limit would be flagged incorrectly: raise the limit if needed.
7. **Ignored scans are not stored on the server.** They record nothing by design; they are shown on the phone only.
8. **Debug APK.** The supplied APK is signed with a debug key. Build a signed release (see `ANDROID_BUILD.md`) before rolling out permanently.
9. **Large data volumes.** Designed and indexed for tens to hundreds of employees. The dashboard loads report periods fully into the browser; for many thousands of sessions per report, server-side aggregation would be preferable.
10. **User creation** is done in the Supabase Dashboard (Authentication > Users); the system intentionally does not use the service-role key, which would be needed to create users from the web app.
