# Supabase Setup

This guide creates the central backend in your own Supabase account. Nothing in this project contains real credentials.

## 1. Create the project

1. Sign in at https://supabase.com and click **New project**.
2. Choose a name (for example `nfc-attendance`), a strong database password (store it in your password manager) and the region **West EU (Ireland)** or **Central EU (Frankfurt)** for data close to the Netherlands.
3. Plan: the Free plan works for testing. For production use the **Pro plan** is recommended: free projects are paused after a period of inactivity and have no automatic daily backups.

## 2. Apply the database migrations

Option A: SQL Editor (no tools needed)

1. Open **SQL Editor > New query**.
2. Paste the full content of `supabase/migrations/20261206000100_schema.sql` and click **Run**.
3. Repeat for `20261206000200_functions.sql` and then `20261206000300_security.sql`, in this order.
4. Each run must end with "Success. No rows returned".

Option B: Supabase CLI

```bash
npm install -g supabase
supabase login
supabase link --project-ref YOUR-PROJECT-REF
supabase db push        # applies supabase/migrations in order
```

## 3. Configure authentication

1. **Authentication > Providers > Email**: keep Email enabled.
2. **Authentication > Sign In / Providers** (or **Settings**): turn **off** "Allow new users to sign up". Accounts are created by an administrator only. (Even if sign-up stays on, a new account has no role and RLS shows it no data.)
3. Optional: disable "Confirm email" if you create users manually with a password, or keep it on and use invitations.
4. **Authentication > URL Configuration**: set **Site URL** to your dashboard address (for example `https://attendance.example.com`).

## 4. Create the first administrator

1. **Authentication > Users > Add user > Create new user**: enter the administrator's email and a strong password, tick "Auto Confirm User".
2. The administrator must also exist as an employee. In **SQL Editor** run (replace the values):

```sql
-- 1. Employee record for the administrator
insert into public.employees (employee_code, full_name) values ('ADMIN-001', 'Full Name Of Administrator');

-- 2. Grant the ADMIN role and link it to that employee
select public.grant_app_role('admin@example.com', 'ADMIN', 'ADMIN-001');
```

After this, all further users are managed in the dashboard (**Users** page): create the user in Supabase Authentication first, then grant the role.

## 5. Create the Android device account

The attendance phone signs in with its own account so the administrator's password is not needed on a shared device:

1. **Authentication > Users > Add user**: e.g. `attendance-device-1@example.com` with a strong password, auto-confirm.
2. Dashboard **Users** page: grant role **DEVICE** (no linked employee).

An administrator can also sign in on the phone; this is required to use "Register My Check-In / Check-Out" and Employee Management on the phone.

## 6. Realtime

The security migration adds `attendance_sessions`, `employees`, `nfc_tags`, `unknown_tag_scans` and `app_settings` to the `supabase_realtime` publication. Verify under **Database > Publications > supabase_realtime**. Realtime respects RLS, so only signed-in staff receive changes.

## 7. Optional: scheduled incomplete-session detection

Detection already runs whenever the dashboard is opened, the phone synchronises or the employee scans again. To also run it every 15 minutes:

1. **Database > Extensions**: enable `pg_cron`.
2. Run `supabase/optional/pg_cron_incomplete_detection.sql` in the SQL Editor.

## 8. Values for the clients

**Project Settings > API** (or **Data API**):

- **Project URL**: `https://YOUR-PROJECT-REF.supabase.co`
- **anon / public key** (also called "publishable key")

These two values go into the dashboard environment variables and the Android setup screen. **Never** use the `service_role` / secret key in either client.

## 9. Backups and maintenance

- Pro plan: daily backups are automatic (**Database > Backups**). Consider Point-in-Time Recovery for stricter requirements.
- Export reports regularly from the dashboard if you need copies outside Supabase.
- Database tests can be run against a local PostgreSQL with `supabase/tests/run_tests.sh` (see the testing report).

## 10. Verify the installation

In the SQL Editor:

```sql
select key, value from public.app_settings order by key;          -- 6 settings
select public.missing_checkout_note_text();                        -- the exact note text
select count(*) from pg_tables where schemaname = 'public' and not rowsecurity;  -- must be 0
```
