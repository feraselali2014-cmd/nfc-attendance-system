# User Guide

## Part A: Android attendance application

### Main screen

| Element | Meaning |
|---|---|
| **Start NFC Scanning** / **Stop NFC Scanning** | Turns attendance registration on or off. When on, the card shows "Ready to scan". |
| **Check Attendance Status** | Read-only verification mode (see below). |
| Present now | Employees with an open session. |
| Active employees | Employees with status Active. |
| Incomplete sessions | Sessions without a recorded check-out. Tap to see the list. |
| Pending sync | Operations saved on the phone that have not been confirmed by the server yet. Tap for the log. |
| Internet connection | Online or Offline. |
| Synchronisation | Up to date, Pending, Pending (offline), Synchronising or Error. |
| Last attendance operation | Most recent registration and whether it is synchronised. |
| **Register My Check-In / My Check-Out** | Administrator only: personal attendance without a tag. |
| **Employee Management** | Administrator only. |

### Registering attendance

1. Tap **Start NFC Scanning**.
2. The employee holds the tag against the back of the phone.
3. The result is shown in large text for a few seconds (tap to close early) with a sound:

| Result | Colour | Sound | Meaning |
|---|---|---|---|
| Checked in | Green | Rising chime | A new session started. Name and time (HH:mm) are shown. |
| Checked out | Blue | Falling chime | The open session was closed. |
| Scan ignored | Amber | Single tone | Less than the minimum interval (default 5 minutes) since the check-in. Nothing was recorded. |
| Unknown NFC tag | Red | Low buzz | The tag is not assigned to anyone. Nothing was recorded; administrators see a warning. |
| Employee archived / other errors | Red | Low buzz | Nothing was recorded. |

If the phone is offline, the result is the same and the message says "Saved on this device. It will be synchronised automatically." Do not uninstall the app or clear its data while operations are pending.

Each employee can check in and out several times a day. The next scan after a check-out starts a new session.

### Check Attendance Status (read-only)

1. Tap **Check Attendance Status**. The card turns blue: "Verification mode (read-only)".
2. Scan the tag. The screen shows one of:
   - "No attendance activity recorded today."
   - "Checked in at HH:mm. No check-out recorded."
   - All of today's sessions with check-in and check-out times.
3. Nothing is ever recorded in this mode. Tap **Exit verification and return to attendance** to go back.

### Administrator: own attendance

Tap **Register My Check-In** on arrival and **Register My Check-Out** when leaving. The same rules apply: no second check-in while checked in, no check-out without a check-in, and the minimum interval.

### Administrator: employee management on the phone (needs internet)

- Search by name or Employee ID and filter by status.
- **Add employee**: Employee ID, full name and notes.
- Open an employee to **Activate**, **Deactivate** (temporarily inactive) or **Archive**.
- **Assign tag / Replace tag**: tap the button and hold the new tag against the phone. **Unassign tag** removes it.
- The employee page shows recent attendance sessions.

### Synchronisation screen

Lists every operation recorded on this phone with its status: Pending, Synchronised, Server result applied (the server decided differently, for example because of a change in the dashboard; the explanation is shown) or Failed (with the error; use **Retry failed**). Operations are never deleted.

### Signing out

Sign-out is blocked while operations are pending, so no attendance can be lost. Connect to the internet and synchronise first.

## Part B: Web administration dashboard

Sign in with an administrator account at the dashboard address in Chrome or Edge.

### Overview
Totals (all, active, temporarily inactive, archived), employees present now, employees not checked in today, open and incomplete sessions, the latest uploads per phone (synchronisation status, including uploads that arrived late after an offline period) and recent attendance activity. A yellow banner appears when unknown tags were scanned. The page refreshes automatically when attendance changes.

### Employees
- **Add employee**, **Edit**, search (name, Employee ID or tag UID) and status filter.
- **Activate**, **Deactivate** (temporarily inactive) or **Archive**, with an optional reason. Attendance history is always kept.
- **Tag**: assign a tag by typing its UID or choosing a registered unassigned tag. Assigning a new tag to an employee who already has one replaces it; the old tag is released and the change is kept in the history. **Unassign current tag** removes it.
- Click a name for the employee page: details, tag history, attendance history for a date range and totals.

Automatic reactivation: if a temporarily inactive employee scans their assigned tag, the system reactivates them, records this in the audit log and registers the check-in.

### Attendance
- Tabs: **All sessions**, **Incomplete (needs review)**, **Open**, **Corrected**. Filter by date range and employee.
- Each row shows date, check-in, check-out, worked time, status and notes. Incomplete rows are highlighted and show the note "Clock-out was not recorded using the NFC system."
- **Enter check-out / Correct**: enter the confirmed time(s) and a reason. The session becomes Corrected. The original values, your account, the time and the reason are stored; the automatic note stays.
- **Resolve without check-out**: confirm that no valid check-out time exists. No working time is counted.
- **Add note** and **History** (notes and all corrections).
- **Manual check-in / check-out**: register attendance for an employee who forgot their tag (reason required; same rules as scans).

### Reports
Choose Daily, Weekly (Monday to Sunday), Monthly, Employee (date range, one or all employees) or Incomplete sessions. Each report has a per-employee summary (days present, sessions, completed and incomplete sessions, worked time) and a session list. Export with **Export sessions CSV**, **Export summary CSV** or **Export XLSX** (two sheets). Worked time only counts sessions with a recorded or corrected check-out.

### NFC Tags
Unknown or unassigned tag scans (acknowledge them, or assign the tag on the Employees page; assigning acknowledges automatically), assigned tags, unassigned tags (register spare tags, retire or restore them) and the full employee-tag history including replacements.

### Settings
Minimum check-in/check-out interval, incomplete-session limit (hours), time zone, Android synchronisation interval, history days on the phone and feedback display time. Changes are validated and audited and reach the phone at its next synchronisation.

### Audit Log
Every administrative and automatic action: who, when, what, with details. Filter by date, action and text; export the page to CSV. Entries cannot be changed or deleted.

### Users
Grant ADMIN or DEVICE roles to users created in Supabase Authentication, link administrators to their employee record, and remove access.

## Part C: Physical tags (NTAG215)

- Only the factory UID is read. Nothing is written to the tags and no personal data is stored on them.
- A lost tag: assign a new tag to the employee (replacement). The old UID stops working immediately for that employee.
- Treat tags like keys: a UID can be copied with special equipment. Report lost tags promptly.
