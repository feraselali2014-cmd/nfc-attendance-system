-- Time handling (spec tests 33-35): Europe/Amsterdam, DST and midnight.
select tests.seed();
select tests.login('00000000-0000-0000-0000-00000000000d');
set role authenticated;

select tests.ok(public.app_timezone() = 'Europe/Amsterdam', '33 default time zone is Europe/Amsterdam');
select tests.ok(public.format_local_time('2026-07-01 06:15:00+00') = '08:15', '33 summer time: 06:15 UTC is 08:15 in Amsterdam (UTC+2)');
select tests.ok(public.format_local_time('2026-01-15 07:15:00+00') = '08:15', '33 winter time: 07:15 UTC is 08:15 in Amsterdam (UTC+1)');

-- 34. Spring forward: 2026-03-29 02:00 -> 03:00. Session 01:30 -> 03:30 local lasts 1 hour.
select public.submit_scan('f0000000-0000-0000-0000-000000000001', '04A1B2C3D4E5F6', '2026-03-29 00:30:00+00'); -- 01:30 CET
select public.submit_scan('f0000000-0000-0000-0000-000000000002', '04A1B2C3D4E5F6', '2026-03-29 01:30:00+00'); -- 03:30 CEST
reset role;
select tests.ok((select worked_minutes from public.v_attendance_report where employee_code = 'EMP-002' and work_date = '2026-03-29') = 60,
  '34 DST start: 01:30 to 03:30 local is counted as 60 minutes');
select tests.ok((select public.format_local_time(check_out_at) from public.attendance_sessions where check_in_at = '2026-03-29 00:30:00+00') = '03:30',
  '34 DST start: check-out displayed as 03:30');

-- 34. Fall back: 2026-10-25 03:00 -> 02:00. Session 01:30 -> 02:30 (second occurrence) lasts 2 hours.
set role authenticated;
select public.submit_scan('f0000000-0000-0000-0000-000000000003', '04112233445566', '2026-10-24 23:30:00+00'); -- 01:30 CEST
select public.submit_scan('f0000000-0000-0000-0000-000000000004', '04112233445566', '2026-10-25 01:30:00+00'); -- 02:30 CET
reset role;
select tests.ok((select worked_minutes from public.v_attendance_report where employee_code = 'EMP-003' and work_date = '2026-10-25') = 120,
  '34 DST end: 01:30 to 02:30 (after fall back) is counted as 120 minutes');

-- 35. Midnight: a session that starts before midnight belongs to the check-in day.
set role authenticated;
select public.submit_scan('f0000000-0000-0000-0000-000000000005', '04A1B2C3D4E5F6', tests.ams('2026-05-10 22:30'));
select public.submit_scan('f0000000-0000-0000-0000-000000000006', '04A1B2C3D4E5F6', tests.ams('2026-05-11 06:30'));
reset role;
select tests.ok((select work_date from public.v_attendance_report where check_in_at = tests.ams('2026-05-10 22:30')) = '2026-05-10', '35 overnight session is reported on the check-in date');
select tests.ok((select worked_minutes from public.v_attendance_report where check_in_at = tests.ams('2026-05-10 22:30')) = 480, '35 overnight session duration is 8 hours');
select tests.ok(public.local_date('2026-05-10 22:30:00+00') = '2026-05-11', '35 22:30 UTC on 10 May is already 11 May in Amsterdam');
set role authenticated;
select tests.ok((public.get_attendance_status('04A1B2C3D4E5F6', '2026-05-11'))->>'status' = 'NO_ACTIVITY', '35 the overnight session is not listed as a new session on the next day');

-- Clock skew protection
select tests.ok((public.submit_scan('f0000000-0000-0000-0000-000000000007', '04A1B2C3D4E5F6', now() + interval '1 day'))->>'outcome' = 'REJECTED_INVALID', 'scan timestamps far in the future are rejected');
