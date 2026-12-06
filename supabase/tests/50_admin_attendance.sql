-- Administrator attendance (spec tests 23-25).
select tests.seed();
select tests.login('00000000-0000-0000-0000-00000000000a');
set role authenticated;

-- 23. Manual administrator check-in
select tests.ok((public.admin_self_attendance('e0000000-0000-0000-0000-000000000001', 'CHECK_IN', tests.ams('2026-05-04 08:00'), 'dev-1'))->>'outcome' = 'CHECK_IN', '23 Register My Check-In works');
-- 25. Duplicate check-in prevented
select tests.ok((public.admin_self_attendance('e0000000-0000-0000-0000-000000000002', 'CHECK_IN', tests.ams('2026-05-04 09:00')))->>'outcome' = 'REJECTED_INVALID', '25 second check-in while checked in is rejected');
-- Too early check-out ignored
select tests.ok((public.admin_self_attendance('e0000000-0000-0000-0000-000000000003', 'CHECK_OUT', tests.ams('2026-05-04 08:02')))->>'outcome' = 'IGNORED_TOO_SOON', '25 check-out within the minimum interval is ignored');
-- 24. Manual administrator check-out
select tests.ok((public.admin_self_attendance('e0000000-0000-0000-0000-000000000004', 'CHECK_OUT', tests.ams('2026-05-04 17:00')))->>'outcome' = 'CHECK_OUT', '24 Register My Check-Out works');
-- 25. Invalid check-out (nothing open)
select tests.ok((public.admin_self_attendance('e0000000-0000-0000-0000-000000000005', 'CHECK_OUT', tests.ams('2026-05-04 17:30')))->>'outcome' = 'REJECTED_INVALID', '25 check-out without an open session is rejected');
-- Idempotent retry
select tests.ok((public.admin_self_attendance('e0000000-0000-0000-0000-000000000004', 'CHECK_OUT', tests.ams('2026-05-04 17:00')))->>'duplicate' = 'true', '29 retried administrator event is not duplicated');
reset role;
select tests.ok((select count(*) from public.attendance_sessions where employee_id = '10000000-0000-0000-0000-000000000001') = 1, '25 exactly one session for the administrator');
select tests.ok((select check_in_source = 'ADMIN_SELF' and check_out_source = 'ADMIN_SELF' from public.attendance_sessions where employee_id = '10000000-0000-0000-0000-000000000001'), '23 source recorded as ADMIN_SELF');
select tests.ok((select count(*) from public.v_attendance_report where employee_code = 'ADMIN-1') = 1, '23 administrator attendance appears in the same report');

-- Device account cannot use the administrator buttons
set role authenticated;
select tests.login('00000000-0000-0000-0000-00000000000d');
select tests.throws($$select public.admin_self_attendance(gen_random_uuid(), 'CHECK_IN', now())$$, 'Administrator permission', 'device account cannot register administrator attendance');

-- Manual attendance for another employee (administrator)
select tests.login('00000000-0000-0000-0000-00000000000a');
select tests.ok((public.admin_manual_attendance('e0000000-0000-0000-0000-000000000010', '10000000-0000-0000-0000-000000000002', 'CHECK_IN', tests.ams('2026-05-04 08:30'), 'Tag forgotten at home'))->>'outcome' = 'CHECK_IN', 'manual check-in for another employee');
select tests.throws($$select public.admin_manual_attendance(gen_random_uuid(), '10000000-0000-0000-0000-000000000002', 'CHECK_OUT', now(), '')$$, 'reason', 'manual attendance requires a reason');
reset role;
select tests.ok((select count(*) from public.audit_logs where action = 'MANUAL_CHECK_IN') = 1, 'manual attendance is audited');
