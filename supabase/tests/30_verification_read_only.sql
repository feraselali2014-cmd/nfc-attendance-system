-- Read-only attendance verification (spec tests 14-16).
select tests.seed();
select tests.login('00000000-0000-0000-0000-00000000000d');
set role authenticated;

select tests.ok((public.get_attendance_status('04A1B2C3D4E5F6', '2026-03-11'))->>'message' = 'No attendance activity recorded today.', '14 status A: no activity');

select public.submit_scan('c0000000-0000-0000-0000-000000000001', '04A1B2C3D4E5F6', tests.ams('2026-03-11 08:00'));
select tests.ok((public.get_attendance_status('04A1B2C3D4E5F6', '2026-03-11'))->>'message' = 'Checked in at 08:00. No check-out recorded.', '14 status B: checked in without check-out (HH:mm in Europe/Amsterdam)');

select public.submit_scan('c0000000-0000-0000-0000-000000000002', '04A1B2C3D4E5F6', tests.ams('2026-03-11 12:00'));
select public.submit_scan('c0000000-0000-0000-0000-000000000003', '04A1B2C3D4E5F6', tests.ams('2026-03-11 13:00'));
select public.submit_scan('c0000000-0000-0000-0000-000000000004', '04A1B2C3D4E5F6', tests.ams('2026-03-11 17:30'));

-- 15. Verification does not modify anything
reset role;
create temp table snapshot as
  select (select count(*) from public.attendance_sessions) s, (select count(*) from public.attendance_events) e,
         (select count(*) from public.scan_submissions) sub, (select count(*) from public.audit_logs) a,
         (select max(updated_at) from public.attendance_sessions) u;
grant select on snapshot to authenticated;
set role authenticated;
select public.get_attendance_status('04A1B2C3D4E5F6', '2026-03-11') from generate_series(1, 5);
select public.get_attendance_status('DEADBEEF9999', '2026-03-11');
select tests.ok((select s = (select count(*) from public.attendance_sessions) and e = (select count(*) from public.attendance_events)
                  and sub = (select count(*) from public.scan_submissions) and u = (select max(updated_at) from public.attendance_sessions) from snapshot),
  '15 verification does not create, update or delete any record');
select tests.ok((select provolatile from pg_proc where proname = 'get_attendance_status') = 's',
  '15 verification function is declared STABLE (the database refuses writes inside it)');

-- 16. Multiple sessions shown
select tests.ok(jsonb_array_length((public.get_attendance_status('04A1B2C3D4E5F6', '2026-03-11'))->'sessions') = 2, '16 both daily sessions are returned');
select tests.ok((public.get_attendance_status('04A1B2C3D4E5F6', '2026-03-11'))->'sessions'->1->>'check_out_time' = '17:30', '16 second session shows check-out time 17:30');
select tests.ok((public.get_attendance_status('04A1B2C3D4E5F6', '2026-03-11'))->>'status' = 'COMPLETED', '16 status C: completed sessions');
select tests.ok((public.get_attendance_status('DEADBEEF9999'))->>'found' = 'false', 'verification of an unknown tag reports that no employee is linked');

-- The 5-minute rule does not apply to verification: immediately after a check-in the status can be read.
select public.submit_scan('c0000000-0000-0000-0000-000000000005', '04112233445566', tests.ams('2026-03-11 09:00'));
select tests.ok((public.get_attendance_status('04112233445566', '2026-03-11'))->>'status' = 'CHECKED_IN', 'verification right after a check-in is not blocked by the interval rule');
