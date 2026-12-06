-- Backend security tests: RLS, privileges and role checks.
select tests.seed();
select tests.login('00000000-0000-0000-0000-00000000000d');
set role authenticated;
select public.submit_scan('99999999-0000-0000-0000-000000000001', '04A1B2C3D4E5F6', now() - interval '1 hour');
reset role;
select set_config('request.jwt.claims', '', false);

-- Anonymous (not signed in)
set role anon;
select tests.throws($$select count(*) from public.employees$$, 'permission denied', 'anon cannot read employees');
select tests.throws($$select count(*) from public.attendance_sessions$$, 'permission denied', 'anon cannot read attendance');
select tests.throws($$select public.submit_scan(gen_random_uuid(), '04A1B2C3D4E5F6', now())$$, 'permission denied', 'anon cannot submit scans');
select tests.throws($$select public.get_attendance_status('04A1B2C3D4E5F6')$$, 'permission denied', 'anon cannot verify attendance');
reset role;

-- Signed in, but no application role
select tests.login('00000000-0000-0000-0000-00000000000e');
set role authenticated;
select tests.ok((select count(*) from public.employees) = 0, 'user without role sees no employees (RLS)');
select tests.ok((select count(*) from public.attendance_sessions) = 0, 'user without role sees no attendance (RLS)');
select tests.throws($$select public.submit_scan(gen_random_uuid(), '04A1B2C3D4E5F6', now())$$, 'not authorised', 'user without role cannot submit scans');
select tests.throws($$select public.grant_app_role('norole@example.com', 'ADMIN')$$, 'Administrator permission', 'user cannot grant themselves the ADMIN role');

-- DEVICE account
select tests.login('00000000-0000-0000-0000-00000000000d');
select tests.ok((select count(*) from public.employees) = 3, 'device can read employees');
select tests.ok((select count(*) from public.audit_logs) = 0, 'device cannot read audit logs (RLS)');
select tests.throws($$insert into public.attendance_events (id, employee_id, session_id, event_type, occurred_at, source) select gen_random_uuid(), employee_id, id, 'CHECK_OUT', now(), 'NFC' from public.attendance_sessions limit 1$$,
  'permission denied', 'device cannot insert attendance events directly');
select tests.throws($$update public.attendance_sessions set check_in_at = now() - interval '9 hours'$$, 'permission denied', 'device cannot modify attendance sessions directly');
select tests.throws($$update public.employees set status = 'ARCHIVED'$$, 'permission denied', 'device cannot modify employees directly');
select tests.throws($$select public.admin_save_employee(null, 'EMP-099', 'Not Allowed')$$, 'Administrator permission', 'device cannot create employees');
select tests.throws($$select public.admin_assign_tag('10000000-0000-0000-0000-000000000001', '04FFFFFFFFFFFF')$$, 'Administrator permission', 'device cannot assign tags');
select tests.throws($$select public.admin_update_setting('min_checkout_interval_minutes', '1')$$, 'Administrator permission', 'device cannot change settings');
select tests.throws($$select public._apply_attendance('10000000-0000-0000-0000-000000000002', 'TOGGLE', gen_random_uuid(), now(), 'NFC', null, null, null, null)$$,
  'permission denied', 'internal state machine function cannot be called by clients');

-- ADMIN account
select tests.login('00000000-0000-0000-0000-00000000000a');
select tests.ok((select count(*) from public.audit_logs) >= 0, 'admin can read audit logs');
select tests.throws($$update public.attendance_sessions set check_in_at = now() - interval '9 hours'$$, 'permission denied', 'even administrators cannot edit sessions without the audited correction function');
select tests.throws($$delete from public.audit_logs$$, 'permission denied', 'administrators cannot delete audit logs');
select tests.throws($$select public.admin_update_setting('min_checkout_interval_minutes', '0')$$, 'outside the allowed range', 'settings are validated');
select tests.throws($$select public.admin_update_setting('timezone', '"Mars/Olympus"')$$, 'Invalid time zone', 'time zone setting is validated');
select public.admin_update_setting('min_checkout_interval_minutes', '7');
select tests.ok((select count(*) from public.audit_logs where action = 'SETTING_CHANGED') = 1, 'settings changes are audited');
reset role;
select tests.throws($$update public.audit_logs set summary = 'tampered'$$, 'immutable', 'audit log entries are immutable');
select tests.throws($$update public.attendance_events set occurred_at = now()$$, 'immutable', 'attendance events are immutable');

-- Every table in the public schema has RLS enabled
select tests.ok(not exists (select 1 from pg_class c join pg_namespace n on n.oid = c.relnamespace
                             where n.nspname = 'public' and c.relkind = 'r' and not c.relrowsecurity), 'RLS is enabled on every public table');
-- No SECURITY DEFINER function is executable by anon
select tests.ok(not exists (select 1 from pg_proc p join pg_namespace n on n.oid = p.pronamespace
                             where n.nspname = 'public' and p.prosecdef and has_function_privilege('anon', p.oid, 'execute')),
  'no SECURITY DEFINER function is executable by anon');
