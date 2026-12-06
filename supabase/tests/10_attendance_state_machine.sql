-- Attendance logic (spec tests 1-9) executed as the DEVICE account.
select tests.seed();
select tests.login('00000000-0000-0000-0000-00000000000d');
set role authenticated;

-- 1. First scan registers CHECK_IN
select tests.ok((public.submit_scan('a0000000-0000-0000-0000-000000000001', '04:a1:b2:c3:d4:e5:f6', tests.ams('2026-03-10 08:00'), 'dev-1', 'Samsung SM-S918B'))->>'outcome' = 'CHECK_IN',
  '01 first scan registers CHECK_IN (UID with separators and lowercase is normalised)');

-- 2. Second scan before 5 minutes is ignored
select tests.ok((public.submit_scan('a0000000-0000-0000-0000-000000000002', '04A1B2C3D4E5F6', tests.ams('2026-03-10 08:04:59')))->>'outcome' = 'IGNORED_TOO_SOON',
  '02 scan at 4m59s is ignored');
select tests.ok((select count(*) from public.attendance_events where employee_id = '10000000-0000-0000-0000-000000000002') = 1,
  '02 ignored scan creates no attendance event');
select tests.ok((public.submit_scan('a0000000-0000-0000-0000-000000000003', '04A1B2C3D4E5F6', tests.ams('2026-03-10 08:01')))->>'message' like 'Scan ignored.%',
  '02 ignored scan returns an explanatory English message');

-- 3. Exactly 5 minutes registers CHECK_OUT
select tests.ok((public.submit_scan('a0000000-0000-0000-0000-000000000004', '04A1B2C3D4E5F6', tests.ams('2026-03-10 08:05:00')))->>'outcome' = 'CHECK_OUT',
  '03 scan at exactly 5 minutes registers CHECK_OUT');

-- 5. Scan after check-out starts a new session
select tests.ok((public.submit_scan('a0000000-0000-0000-0000-000000000005', '04A1B2C3D4E5F6', tests.ams('2026-03-10 12:30')))->>'outcome' = 'CHECK_IN',
  '05 scan after check-out starts a new session');

-- 4. More than 5 minutes registers CHECK_OUT
select tests.ok((public.submit_scan('a0000000-0000-0000-0000-000000000006', '04A1B2C3D4E5F6', tests.ams('2026-03-10 17:00')))->>'outcome' = 'CHECK_OUT',
  '04 scan after more than 5 minutes registers CHECK_OUT');

-- 6. Multiple sessions per day
select tests.ok((select count(*) from public.attendance_sessions where employee_id = '10000000-0000-0000-0000-000000000002' and status = 'COMPLETED') = 2,
  '06 two completed sessions exist for the same day');

-- 7. Duplicate scan handling (same event ID resent, e.g. network retry)
select tests.ok((public.submit_scan('a0000000-0000-0000-0000-000000000006', '04A1B2C3D4E5F6', tests.ams('2026-03-10 17:00')))->>'duplicate' = 'true',
  '07 resending the same event ID is recognised as a duplicate');
select tests.ok((select count(*) from public.attendance_events where employee_id = '10000000-0000-0000-0000-000000000002') = 4,
  '07 duplicate submission does not create another event');

-- 8. Prevention of multiple open sessions (database constraint)
reset role;
select tests.throws($$insert into public.attendance_sessions (employee_id, status, check_in_at) values
  ('10000000-0000-0000-0000-000000000003', 'OPEN', now() - interval '2 hours'),
  ('10000000-0000-0000-0000-000000000003', 'OPEN', now() - interval '1 hour')$$,
  'attendance_sessions_one_open_per_employee', '08 database rejects two open sessions for one employee');
set role authenticated;
-- 8b. Concurrent-style double check-in through the API cannot open a second session
select public.submit_scan('a0000000-0000-0000-0000-000000000010', '04112233445566', tests.ams('2026-03-10 09:00'));
select tests.ok((public.submit_scan('a0000000-0000-0000-0000-000000000011', '04112233445566', tests.ams('2026-03-10 09:00:30')))->>'outcome' = 'IGNORED_TOO_SOON',
  '08 second scan within the interval does not open another session');
select tests.ok((select count(*) from public.attendance_sessions where employee_id = '10000000-0000-0000-0000-000000000003' and status = 'OPEN') = 1,
  '08 exactly one open session for the employee');

-- 9. Unknown NFC tag rejection
select tests.ok((public.submit_scan('a0000000-0000-0000-0000-000000000020', 'DEADBEEF0001', tests.ams('2026-03-10 09:10')))->>'outcome' = 'UNKNOWN_TAG',
  '09 unknown tag is rejected');
reset role;
select tests.ok((select count(*) from public.employees) = 3, '09 unknown tag does not create an employee');
select tests.ok((select count(*) from public.unknown_tag_scans where uid = 'DEADBEEF0001') = 1, '09 unknown tag is reported for administrators');
select tests.ok((select count(*) from public.attendance_events where tag_uid = 'DEADBEEF0001') = 0, '09 unknown tag creates no attendance event');

-- Configurable interval
select tests.login('00000000-0000-0000-0000-00000000000a');
set role authenticated;
select public.admin_update_setting('min_checkout_interval_minutes', '10'::jsonb);
select tests.ok((public.submit_scan('a0000000-0000-0000-0000-000000000030', '04112233445566', tests.ams('2026-03-10 09:07')))->>'outcome' = 'IGNORED_TOO_SOON',
  '06b interval setting of 10 minutes ignores a scan after 7 minutes');
select tests.ok((public.submit_scan('a0000000-0000-0000-0000-000000000031', '04112233445566', tests.ams('2026-03-10 09:10')))->>'outcome' = 'CHECK_OUT',
  '06b interval setting of 10 minutes allows check-out after 10 minutes');

-- Out-of-order (conflict) handling: an older offline scan arriving late is kept but not applied
select tests.ok((public.submit_scan('a0000000-0000-0000-0000-000000000032', '04112233445566', tests.ams('2026-03-10 08:30')))->>'outcome' = 'REJECTED_OUT_OF_ORDER',
  '31 late scan older than the latest event is not applied');
reset role;
select tests.ok((select count(*) from public.scan_submissions where id = 'a0000000-0000-0000-0000-000000000032') = 1,
  '31 late scan is preserved in the submission ledger for review (never silently discarded)');
