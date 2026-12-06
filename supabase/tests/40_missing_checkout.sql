-- Missing check-out handling (spec tests 17-22).
select tests.seed();
select tests.login('00000000-0000-0000-0000-00000000000d');
set role authenticated;

select public.submit_scan('d0000000-0000-0000-0000-000000000001', '04A1B2C3D4E5F6', tests.ams('2026-04-01 08:00'));

-- Not flagged while the session may still be legitimately open (default limit 16 hours)
select tests.ok(public.detect_incomplete_sessions(tests.ams('2026-04-01 23:59')) = 0, '17 an open session is not flagged before the configured limit (15h59m)');
select tests.ok((select status from public.attendance_sessions where employee_id = '10000000-0000-0000-0000-000000000002') = 'OPEN', '17 session still open within the limit');

-- 17. Detection after the limit
select tests.ok(public.detect_incomplete_sessions(tests.ams('2026-04-02 00:00')) = 1, '17 session flagged as incomplete at the 16-hour limit');
select tests.ok((select status from public.attendance_sessions where employee_id = '10000000-0000-0000-0000-000000000002') = 'INCOMPLETE', '17 status is INCOMPLETE');
select tests.ok(public.detect_incomplete_sessions(tests.ams('2026-04-02 06:00')) = 0, '17 detection is idempotent');

-- 18. Exact note text
select tests.ok((select body from public.attendance_notes n join public.attendance_sessions s on s.id = n.session_id
                  where s.employee_id = '10000000-0000-0000-0000-000000000002' and n.note_type = 'MISSING_CHECKOUT_AUTO')
                 = 'Clock-out was not recorded using the NFC system.', '18 exact automatic English note is generated');

-- 19. No invented check-out timestamp and no CHECK_OUT event
select tests.ok((select check_out_at from public.attendance_sessions where employee_id = '10000000-0000-0000-0000-000000000002') is null, '19 no check-out timestamp invented');
select tests.ok((select count(*) from public.attendance_events where employee_id = '10000000-0000-0000-0000-000000000002' and event_type = 'CHECK_OUT') = 0, '19 no false CHECK_OUT event created');
select tests.ok((select check_in_at from public.attendance_sessions where employee_id = '10000000-0000-0000-0000-000000000002') = tests.ams('2026-04-01 08:00'), '17 original check-in timestamp preserved');

-- 20. Visible in the report view, without worked minutes
select tests.ok((select had_missing_checkout and worked_minutes is null from public.v_attendance_report where employee_code = 'EMP-002'), '20 incomplete session appears in the report with no worked hours');

-- Next scan starts a new session (the stale session is not closed by it)
select tests.ok((public.submit_scan('d0000000-0000-0000-0000-000000000002', '04A1B2C3D4E5F6', tests.ams('2026-04-02 08:00')))->>'outcome' = 'CHECK_IN', 'next scan after an incomplete session is a new CHECK_IN');

-- Stale session flagged at scan time even without the scheduled job
select public.submit_scan('d0000000-0000-0000-0000-000000000003', '04112233445566', tests.ams('2026-04-01 07:00'));
select tests.ok((public.submit_scan('d0000000-0000-0000-0000-000000000004', '04112233445566', tests.ams('2026-04-02 07:30')))->>'outcome' = 'CHECK_IN',
  'a scan 24h after an unclosed check-in starts a new session');
select tests.ok((select count(*) from public.attendance_sessions where employee_id = '10000000-0000-0000-0000-000000000003' and status = 'INCOMPLETE') = 1,
  'the stale session was flagged INCOMPLETE with the note instead of being closed');

-- Devices cannot correct sessions
select tests.throws($$select public.admin_correct_session((select id from public.attendance_sessions where status = 'INCOMPLETE' and employee_id = '10000000-0000-0000-0000-000000000002'), tests.ams('2026-04-01 16:30'), 'Forgot to scan')$$,
  'Administrator permission', 'device accounts cannot correct attendance');

-- 21. Administrative correction with history
select tests.login('00000000-0000-0000-0000-00000000000a');
select tests.throws($$select public.admin_correct_session((select id from public.attendance_sessions where status = 'INCOMPLETE' and employee_id = '10000000-0000-0000-0000-000000000002'), tests.ams('2026-04-01 07:00'), 'Wrong')$$,
  'later than the check-in', 'correction before check-in is rejected');
select tests.throws($$select public.admin_correct_session((select id from public.attendance_sessions where status = 'INCOMPLETE' and employee_id = '10000000-0000-0000-0000-000000000002'), tests.ams('2026-04-01 16:30'), '')$$,
  'reason', 'correction requires a reason');
select tests.throws($$select public.admin_correct_session((select id from public.attendance_sessions where status = 'INCOMPLETE' and employee_id = '10000000-0000-0000-0000-000000000002'), tests.ams('2026-04-02 09:00'), 'Overlap test')$$,
  'overlap', 'correction overlapping the next session is rejected');
select public.admin_correct_session((select id from public.attendance_sessions where status = 'INCOMPLETE' and employee_id = '10000000-0000-0000-0000-000000000002'),
  tests.ams('2026-04-01 16:30'), 'Employee confirmed leaving at 16:30; supervisor approved.');
reset role;
select tests.ok((select status from public.attendance_sessions where check_in_at = tests.ams('2026-04-01 08:00')) = 'CORRECTED', '21 session status is CORRECTED');
select tests.ok((select old_check_out_at is null and new_check_out_at = tests.ams('2026-04-01 16:30') and old_status = 'INCOMPLETE'
                       and corrected_by = '00000000-0000-0000-0000-00000000000a' and corrected_by_email = 'admin@example.com'
                   from public.attendance_corrections), '21 correction records who, when, original and updated values');
select tests.ok((select count(*) from public.audit_logs where action = 'ATTENDANCE_CORRECTED') = 1, '21 correction is in the audit log');

-- 22. Original note preserved after correction
select tests.ok((select count(*) from public.attendance_notes n join public.attendance_sessions s on s.id = n.session_id
                  where s.check_in_at = tests.ams('2026-04-01 08:00') and n.body = 'Clock-out was not recorded using the NFC system.') = 1,
  '22 automatic note preserved after correction');
select tests.throws($$update public.attendance_notes set body = 'changed' where note_type = 'MISSING_CHECKOUT_AUTO'$$, 'cannot be modified', '22 automatic note cannot be edited');
select tests.ok((select worked_minutes from public.v_attendance_report where check_in_at = tests.ams('2026-04-01 08:00')) = 510, '21 corrected session counts 8h30m');
select tests.ok((select had_missing_checkout from public.v_attendance_report where check_in_at = tests.ams('2026-04-01 08:00')), '22 report still shows the session had a missing check-out');

-- Resolve without check-out
set role authenticated;
select public.admin_resolve_without_checkout((select id from public.attendance_sessions where status = 'INCOMPLETE' and employee_id = '10000000-0000-0000-0000-000000000003'), 'Could not be verified.');
reset role;
select tests.ok((select status from public.attendance_sessions where check_in_at = tests.ams('2026-04-01 07:00')) = 'RESOLVED_NO_CHECKOUT', 'incomplete session can be resolved without inventing a time');
select tests.ok((select worked_minutes from public.v_attendance_report where check_in_at = tests.ams('2026-04-01 07:00')) is null, 'resolved-without-check-out session has no worked hours');

-- Configurable detection limit
set role authenticated;
select public.admin_update_setting('incomplete_session_after_hours', '20'::jsonb);
select tests.ok(public.detect_incomplete_sessions(tests.ams('2026-04-03 03:00')) = 0, 'with a 20-hour limit a session open for 19 hours is not flagged');
select tests.ok(public.detect_incomplete_sessions(tests.ams('2026-04-03 04:00')) = 2, 'with a 20-hour limit both sessions are flagged after 20 hours');
