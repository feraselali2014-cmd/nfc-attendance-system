-- Employee management (spec tests 10-13) executed as ADMIN.
select tests.seed();
select tests.login('00000000-0000-0000-0000-00000000000a');
set role authenticated;

-- Create
select public.admin_save_employee(null, 'EMP-010', '  Dana   Dekker ', 'Night shift');
select tests.ok((select full_name from public.employees where employee_code = 'EMP-010') = 'Dana Dekker', 'create employee normalises whitespace');
select tests.throws($$select public.admin_save_employee(null, 'emp-010', 'Someone Else')$$, 'already in use', 'employee ID must be unique (case-insensitive)');
select tests.throws($$select public.admin_save_employee(null, 'BAD ID!', 'Someone Else')$$, 'Employee ID must be', 'employee ID format is validated');
select tests.throws($$select public.admin_save_employee(null, 'EMP-011', 'X')$$, 'Full name must be', 'full name length is validated');

-- 11. Deactivation
select public.admin_set_employee_status('10000000-0000-0000-0000-000000000002', 'TEMPORARILY_INACTIVE', 'Long leave');
select tests.ok((select status from public.employees where id = '10000000-0000-0000-0000-000000000002') = 'TEMPORARILY_INACTIVE', '11 employee deactivated');
select tests.ok((select count(*) from public.audit_logs where action = 'EMPLOYEE_DEACTIVATED') = 1, '11 deactivation is audited');

-- 10. Activation
select public.admin_set_employee_status('10000000-0000-0000-0000-000000000003', 'TEMPORARILY_INACTIVE');
select public.admin_set_employee_status('10000000-0000-0000-0000-000000000003', 'ACTIVE');
select tests.ok((select status from public.employees where id = '10000000-0000-0000-0000-000000000003') = 'ACTIVE', '10 employee activated');
select tests.ok((select count(*) from public.audit_logs where action = 'EMPLOYEE_ACTIVATED') = 1, '10 activation is audited');

-- 13. History preserved when deactivated: create history first
select tests.login('00000000-0000-0000-0000-00000000000d');
select public.submit_scan('b0000000-0000-0000-0000-000000000001', '04112233445566', tests.ams('2026-01-05 08:00'));
select public.submit_scan('b0000000-0000-0000-0000-000000000002', '04112233445566', tests.ams('2026-01-05 16:00'));
select tests.login('00000000-0000-0000-0000-00000000000a');
select public.admin_set_employee_status('10000000-0000-0000-0000-000000000003', 'ARCHIVED', 'Left the company');
select tests.ok((select count(*) from public.attendance_sessions where employee_id = '10000000-0000-0000-0000-000000000003') = 1, '13 archiving keeps attendance history');
select tests.throws($$delete from public.attendance_sessions$$, 'permission denied', '13 clients cannot delete attendance sessions');
reset role;
select tests.throws($$delete from public.attendance_sessions$$, 'not allowed', '13 even the database owner cannot delete attendance history (trigger)');
select tests.throws($$delete from public.employees where employee_code = 'EMP-003'$$, 'not allowed', '13 employees cannot be deleted');
set role authenticated;

-- Archived employee scanning: no attendance
select tests.login('00000000-0000-0000-0000-00000000000d');
select tests.ok((public.submit_scan('b0000000-0000-0000-0000-000000000003', '04112233445566', tests.ams('2026-02-01 08:00')))->>'outcome' = 'EMPLOYEE_ARCHIVED', 'archived employee scan is rejected');

-- 12. Automatic reactivation with the previously assigned tag (months later)
select tests.ok((public.submit_scan('b0000000-0000-0000-0000-000000000004', '04A1B2C3D4E5F6', tests.ams('2026-06-15 07:55')))->>'reactivated' = 'true',
  '12 temporarily inactive employee is reactivated by scanning');
reset role;
select tests.ok((select status from public.employees where id = '10000000-0000-0000-0000-000000000002') = 'ACTIVE', '12 employee status is ACTIVE again');
select tests.ok((select count(*) from public.audit_logs where action = 'EMPLOYEE_AUTO_REACTIVATED' and entity_id = '10000000-0000-0000-0000-000000000002') = 1, '12 reactivation is recorded in the audit log');
select tests.ok((select count(*) from public.attendance_sessions where employee_id = '10000000-0000-0000-0000-000000000002' and status = 'OPEN') = 1, '12 the scan also registered a check-in');

-- Tag management: assign, replace, unassign
set role authenticated;
select tests.login('00000000-0000-0000-0000-00000000000a');
select public.admin_assign_tag((select id from public.employees where employee_code = 'EMP-010'), '04-99-88-77-66-55-44');
select tests.throws($$select public.admin_assign_tag('10000000-0000-0000-0000-000000000001', '04998877665544')$$, 'already assigned', 'a tag cannot be assigned to two employees');
select public.admin_assign_tag((select id from public.employees where employee_code = 'EMP-010'), '04000000000001', 'Lost tag');
select tests.ok((select uid from public.nfc_tags where employee_id = (select id from public.employees where employee_code = 'EMP-010')) = '04000000000001', 'tag replacement assigns the new tag');
select tests.ok((select employee_id from public.nfc_tags where uid = '04998877665544') is null, 'tag replacement releases the old tag');
select tests.ok((select count(*) from public.tag_assignment_history where tag_uid = '04998877665544' and unassigned_at is not null) = 1, 'tag replacement is kept in history');
select tests.ok((select count(*) from public.audit_logs where action = 'TAG_REPLACED') = 1, 'tag replacement is audited');
select public.admin_unassign_tag((select id from public.employees where employee_code = 'EMP-010'));
select tests.ok((select count(*) from public.nfc_tags where employee_id = (select id from public.employees where employee_code = 'EMP-010')) = 0, 'tag unassigned');
select tests.login('00000000-0000-0000-0000-00000000000d');
select tests.ok((public.submit_scan('b0000000-0000-0000-0000-000000000005', '04000000000001', tests.ams('2026-06-15 09:00')))->>'outcome' = 'UNKNOWN_TAG', 'an unassigned tag is treated as unknown');
