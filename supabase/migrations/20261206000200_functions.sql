-- =============================================================================
-- NFC Attendance Management System
-- Migration 0200: Business rules (attendance state machine, administration RPCs)
--
-- All attendance writes go through these SECURITY DEFINER functions. Clients
-- (Android and web) have no direct INSERT/UPDATE/DELETE privileges on
-- attendance tables, so the rules below are enforced for every client.
-- =============================================================================

-- -----------------------------------------------------------------------------
-- Helpers: identity and roles
-- -----------------------------------------------------------------------------
create or replace function public.current_app_role()
returns public.app_role
language sql
stable
security definer
set search_path = public
as $$
  select role from public.user_roles where user_id = auth.uid();
$$;

create or replace function public.is_admin()
returns boolean
language sql
stable
security definer
set search_path = public
as $$
  select coalesce((select role = 'ADMIN' from public.user_roles where user_id = auth.uid()), false);
$$;

create or replace function public.is_staff()
returns boolean
language sql
stable
security definer
set search_path = public
as $$
  select exists (select 1 from public.user_roles where user_id = auth.uid());
$$;

create or replace function public._require_admin()
returns void
language plpgsql
stable
security definer
set search_path = public
as $$
begin
  if not public.is_admin() then
    raise exception 'Administrator permission is required for this operation.' using errcode = '42501';
  end if;
end;
$$;

create or replace function public._require_staff()
returns void
language plpgsql
stable
security definer
set search_path = public
as $$
begin
  if not public.is_staff() then
    raise exception 'You are not authorised to use the attendance system.' using errcode = '42501';
  end if;
end;
$$;

create or replace function public._actor_email()
returns text
language sql
stable
security definer
set search_path = public
as $$
  select coalesce((select email from auth.users where id = auth.uid()), 'system');
$$;

create or replace function public._audit(
  p_action text, p_entity_type text, p_entity_id text, p_summary text, p_details jsonb default '{}'::jsonb
)
returns void
language plpgsql
security definer
set search_path = public
as $$
begin
  insert into public.audit_logs (actor_user_id, actor_email, action, entity_type, entity_id, summary, details)
  values (auth.uid(), public._actor_email(), p_action, p_entity_type, p_entity_id, p_summary, coalesce(p_details, '{}'::jsonb));
end;
$$;

-- -----------------------------------------------------------------------------
-- Helpers: settings, time and tags
-- -----------------------------------------------------------------------------
create or replace function public.get_setting_int(p_key text, p_default integer)
returns integer
language sql
stable
security definer
set search_path = public
as $$
  select coalesce((select (value #>> '{}')::integer from public.app_settings where key = p_key), p_default);
$$;

create or replace function public.app_timezone()
returns text
language sql
stable
security definer
set search_path = public
as $$
  select coalesce((select value #>> '{}' from public.app_settings where key = 'timezone'), 'Europe/Amsterdam');
$$;

create or replace function public.local_date(p_ts timestamptz)
returns date
language sql
stable
security definer
set search_path = public
as $$
  select (p_ts at time zone public.app_timezone())::date;
$$;

create or replace function public.format_local_time(p_ts timestamptz)
returns text
language sql
stable
security definer
set search_path = public
as $$
  select to_char(p_ts at time zone public.app_timezone(), 'HH24:MI');
$$;

-- Normalise a UID such as "04:a1:b2:c3:d4:e5:f6" to "04A1B2C3D4E5F6".
create or replace function public.normalize_tag_uid(p_uid text)
returns text
language sql
immutable
as $$
  select upper(regexp_replace(coalesce(p_uid, ''), '[^0-9A-Fa-f]', '', 'g'));
$$;

-- -----------------------------------------------------------------------------
-- Missing check-out handling
-- -----------------------------------------------------------------------------
-- The exact note text required by the specification.
create or replace function public.missing_checkout_note_text()
returns text
language sql
immutable
as $$
  select 'Clock-out was not recorded using the NFC system.'::text;
$$;

-- Mark one OPEN session as INCOMPLETE. Never invents a check-out time.
create or replace function public._flag_session_incomplete(p_session_id uuid, p_now timestamptz)
returns void
language plpgsql
security definer
set search_path = public
as $$
declare
  v_session public.attendance_sessions;
begin
  update public.attendance_sessions
     set status = 'INCOMPLETE', incomplete_flagged_at = p_now
   where id = p_session_id and status = 'OPEN'
  returning * into v_session;

  if not found then
    return;
  end if;

  insert into public.attendance_notes (session_id, note_type, body)
  values (p_session_id, 'MISSING_CHECKOUT_AUTO', public.missing_checkout_note_text())
  on conflict do nothing;

  insert into public.audit_logs (actor_user_id, actor_email, action, entity_type, entity_id, summary, details)
  values (null, 'system', 'SESSION_FLAGGED_INCOMPLETE', 'attendance_session', p_session_id::text,
          'Attendance session flagged as incomplete because no check-out was recorded.',
          jsonb_build_object('employee_id', v_session.employee_id, 'check_in_at', v_session.check_in_at,
                             'flagged_at', p_now));
end;
$$;

-- Flag every OPEN session whose check-in is older than the configured limit.
-- Safe to call repeatedly (scheduled job, dashboard load, Android sync).
create or replace function public.detect_incomplete_sessions(p_now timestamptz default now())
returns integer
language plpgsql
security definer
set search_path = public
as $$
declare
  v_hours integer := public.get_setting_int('incomplete_session_after_hours', 16);
  v_count integer := 0;
  r record;
begin
  if auth.uid() is not null then
    perform public._require_staff();
  end if;
  -- Only allow evaluating "now" or the past; the future would wrongly flag active sessions.
  if p_now > now() + interval '1 minute' then
    p_now := now();
  end if;
  for r in
    select id from public.attendance_sessions
     where status = 'OPEN' and check_in_at <= p_now - make_interval(hours => v_hours)
     for update skip locked
  loop
    perform public._flag_session_incomplete(r.id, p_now);
    v_count := v_count + 1;
  end loop;
  return v_count;
end;
$$;

-- -----------------------------------------------------------------------------
-- Core attendance state machine
-- p_mode: TOGGLE (NFC scan), CHECK_IN or CHECK_OUT (explicit buttons)
-- Caller must already hold a row lock on the employee.
-- -----------------------------------------------------------------------------
create or replace function public._apply_attendance(
  p_employee_id uuid,
  p_mode        text,
  p_event_id    uuid,
  p_at          timestamptz,
  p_source      public.event_source,
  p_tag_uid     text,
  p_device_id   text,
  p_device_info text,
  p_session_id  uuid
)
returns table (outcome public.scan_outcome, session_id uuid, message text)
language plpgsql
security definer
set search_path = public
as $$
declare
  v_interval_min integer := public.get_setting_int('min_checkout_interval_minutes', 5);
  v_incomplete_h integer := public.get_setting_int('incomplete_session_after_hours', 16);
  v_open         public.attendance_sessions;
  v_last_event   timestamptz;
  v_name         text;
  v_new_session  uuid;
  v_remaining    integer;
begin
  select full_name into v_name from public.employees where id = p_employee_id;

  -- Out-of-order protection: an event older than the employee's latest recorded
  -- event cannot be applied without rewriting history. It is kept in the
  -- submission ledger for administrator review instead of being discarded.
  select max(occurred_at) into v_last_event from public.attendance_events where employee_id = p_employee_id;
  if v_last_event is not null and p_at < v_last_event then
    return query select 'REJECTED_OUT_OF_ORDER'::public.scan_outcome, null::uuid,
      format('Scan for %s at %s is older than the latest recorded event and was not applied. An administrator should review it.',
             v_name, public.format_local_time(p_at));
    return;
  end if;

  select * into v_open from public.attendance_sessions s
   where s.employee_id = p_employee_id and s.status = 'OPEN'
   for update;

  -- A session that exceeded the incomplete limit is flagged before a new scan is evaluated,
  -- so the new scan starts a fresh session instead of closing a stale one.
  if found and v_open.check_in_at <= p_at - make_interval(hours => v_incomplete_h) then
    perform public._flag_session_incomplete(v_open.id, p_at);
    v_open := null;
  end if;

  if v_open.id is not null then
    if p_mode = 'CHECK_IN' then
      return query select 'REJECTED_INVALID'::public.scan_outcome, v_open.id,
        format('%s is already checked in since %s. A new check-in is not allowed.', v_name, public.format_local_time(v_open.check_in_at));
      return;
    end if;

    if p_at < v_open.check_in_at + make_interval(mins => v_interval_min) then
      v_remaining := ceil(extract(epoch from (v_open.check_in_at + make_interval(mins => v_interval_min) - p_at)) / 60.0);
      return query select 'IGNORED_TOO_SOON'::public.scan_outcome, v_open.id,
        format('Scan ignored. %s checked in at %s. A check-out is possible after %s minutes (about %s minute(s) remaining).',
               v_name, public.format_local_time(v_open.check_in_at), v_interval_min, v_remaining);
      return;
    end if;

    update public.attendance_sessions
       set status = 'COMPLETED', check_out_at = p_at, check_out_event_id = p_event_id, check_out_source = p_source
     where id = v_open.id;

    insert into public.attendance_events (id, employee_id, session_id, event_type, occurred_at, source, tag_uid, device_id, device_info, recorded_by)
    values (p_event_id, p_employee_id, v_open.id, 'CHECK_OUT', p_at, p_source, p_tag_uid, p_device_id, p_device_info, auth.uid());

    return query select 'CHECK_OUT'::public.scan_outcome, v_open.id,
      format('%s checked out at %s.', v_name, public.format_local_time(p_at));
    return;
  end if;

  -- No open session.
  if p_mode = 'CHECK_OUT' then
    return query select 'REJECTED_INVALID'::public.scan_outcome, null::uuid,
      format('%s has no open attendance session. A check-out is not possible.', v_name);
    return;
  end if;

  v_new_session := coalesce(p_session_id, gen_random_uuid());
  if exists (select 1 from public.attendance_sessions where id = v_new_session) then
    v_new_session := gen_random_uuid();
  end if;

  insert into public.attendance_sessions (id, employee_id, status, check_in_at, check_in_event_id, check_in_source)
  values (v_new_session, p_employee_id, 'OPEN', p_at, p_event_id, p_source);

  insert into public.attendance_events (id, employee_id, session_id, event_type, occurred_at, source, tag_uid, device_id, device_info, recorded_by)
  values (p_event_id, p_employee_id, v_new_session, 'CHECK_IN', p_at, p_source, p_tag_uid, p_device_id, p_device_info, auth.uid());

  return query select 'CHECK_IN'::public.scan_outcome, v_new_session,
    format('%s checked in at %s.', v_name, public.format_local_time(p_at));
end;
$$;

-- Builds the JSON response returned to clients from a ledger row.
create or replace function public._submission_result(p_id uuid, p_duplicate boolean)
returns jsonb
language sql
stable
security definer
set search_path = public
as $$
  select jsonb_build_object(
    'event_id', s.id,
    'outcome', s.outcome,
    'message', s.message,
    'employee_id', s.employee_id,
    'employee_name', e.full_name,
    'employee_code', e.employee_code,
    'session_id', s.session_id,
    'session', (select to_jsonb(x) from public.attendance_sessions x where x.id = s.session_id),
    'occurred_at', s.occurred_at,
    'reactivated', s.reactivated,
    'duplicate', p_duplicate
  )
  from public.scan_submissions s
  left join public.employees e on e.id = s.employee_id
  where s.id = p_id;
$$;

-- -----------------------------------------------------------------------------
-- RPC: NFC scan submitted by the Android device (online or replayed from the offline queue)
-- -----------------------------------------------------------------------------
create or replace function public.submit_scan(
  p_event_id    uuid,
  p_tag_uid     text,
  p_occurred_at timestamptz,
  p_device_id   text default null,
  p_device_info text default null,
  p_session_id  uuid default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_uid       text := public.normalize_tag_uid(p_tag_uid);
  v_tag       public.nfc_tags;
  v_employee  public.employees;
  v_result    record;
  v_reactivated boolean := false;
begin
  perform public._require_staff();

  if p_event_id is null or p_occurred_at is null then
    raise exception 'Event ID and timestamp are required.' using errcode = '22023';
  end if;

  -- Serialise requests carrying the same event ID, then check idempotency.
  perform pg_advisory_xact_lock(hashtextextended(p_event_id::text, 0));
  if exists (select 1 from public.scan_submissions where id = p_event_id) then
    return public._submission_result(p_event_id, true);
  end if;

  if p_occurred_at > now() + interval '10 minutes' then
    insert into public.scan_submissions (id, request_type, tag_uid, occurred_at, outcome, message, device_id, device_info, submitted_by)
    values (p_event_id, 'NFC_SCAN', v_uid, p_occurred_at, 'REJECTED_INVALID',
            'The scan timestamp is in the future. Check the date and time settings of the device.', p_device_id, p_device_info, auth.uid());
    return public._submission_result(p_event_id, false);
  end if;

  select * into v_tag from public.nfc_tags where uid = v_uid and employee_id is not null and not retired;

  if not found then
    insert into public.unknown_tag_scans (id, uid, scanned_at, device_id, reported_by)
    values (p_event_id, case when v_uid = '' then 'EMPTY' else v_uid end, p_occurred_at, p_device_id, auth.uid())
    on conflict (id) do nothing;
    insert into public.scan_submissions (id, request_type, tag_uid, occurred_at, outcome, message, device_id, device_info, submitted_by)
    values (p_event_id, 'NFC_SCAN', v_uid, p_occurred_at, 'UNKNOWN_TAG',
            format('Unknown or unassigned NFC tag (%s). No attendance was recorded. An administrator has been notified.', v_uid),
            p_device_id, p_device_info, auth.uid());
    return public._submission_result(p_event_id, false);
  end if;

  select * into v_employee from public.employees where id = v_tag.employee_id for update;

  if v_employee.status = 'ARCHIVED' then
    insert into public.scan_submissions (id, request_type, tag_uid, employee_id, occurred_at, outcome, message, device_id, device_info, submitted_by)
    values (p_event_id, 'NFC_SCAN', v_uid, v_employee.id, p_occurred_at, 'EMPLOYEE_ARCHIVED',
            format('%s is archived. No attendance was recorded. Contact an administrator.', v_employee.full_name),
            p_device_id, p_device_info, auth.uid());
    perform public._audit('ARCHIVED_EMPLOYEE_SCAN', 'employee', v_employee.id::text,
      format('Archived employee %s scanned NFC tag %s. No attendance was recorded.', v_employee.full_name, v_uid),
      jsonb_build_object('event_id', p_event_id, 'occurred_at', p_occurred_at));
    return public._submission_result(p_event_id, false);
  end if;

  if v_employee.status = 'TEMPORARILY_INACTIVE' then
    update public.employees set status = 'ACTIVE', status_changed_at = now() where id = v_employee.id;
    v_reactivated := true;
    perform public._audit('EMPLOYEE_AUTO_REACTIVATED', 'employee', v_employee.id::text,
      format('%s was automatically reactivated after scanning the assigned NFC tag %s.', v_employee.full_name, v_uid),
      jsonb_build_object('previous_status', 'TEMPORARILY_INACTIVE', 'new_status', 'ACTIVE', 'event_id', p_event_id, 'occurred_at', p_occurred_at));
  end if;

  select * into v_result from public._apply_attendance(
    v_employee.id, 'TOGGLE', p_event_id, p_occurred_at, 'NFC', v_uid, p_device_id, p_device_info, p_session_id);

  insert into public.scan_submissions (id, request_type, tag_uid, employee_id, occurred_at, outcome, message, session_id, reactivated, device_id, device_info, submitted_by)
  values (p_event_id, 'NFC_SCAN', v_uid, v_employee.id, p_occurred_at, v_result.outcome,
          case when v_reactivated then v_result.message || ' The employee was automatically reactivated.' else v_result.message end,
          v_result.session_id, v_reactivated, p_device_id, p_device_info, auth.uid());

  return public._submission_result(p_event_id, false);
end;
$$;

-- -----------------------------------------------------------------------------
-- RPC: "Register My Check-In" / "Register My Check-Out" for the signed-in administrator
-- -----------------------------------------------------------------------------
create or replace function public.admin_self_attendance(
  p_event_id    uuid,
  p_action      text,
  p_occurred_at timestamptz,
  p_device_id   text default null,
  p_device_info text default null,
  p_session_id  uuid default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_employee_id uuid;
  v_employee    public.employees;
  v_result      record;
  v_type        text;
begin
  perform public._require_admin();
  if p_action not in ('CHECK_IN', 'CHECK_OUT') then
    raise exception 'Action must be CHECK_IN or CHECK_OUT.' using errcode = '22023';
  end if;
  if p_event_id is null or p_occurred_at is null then
    raise exception 'Event ID and timestamp are required.' using errcode = '22023';
  end if;

  perform pg_advisory_xact_lock(hashtextextended(p_event_id::text, 0));
  if exists (select 1 from public.scan_submissions where id = p_event_id) then
    return public._submission_result(p_event_id, true);
  end if;

  select employee_id into v_employee_id from public.user_roles where user_id = auth.uid();
  if v_employee_id is null then
    raise exception 'Your administrator account is not linked to an employee record.' using errcode = 'P0001';
  end if;

  v_type := case p_action when 'CHECK_IN' then 'SELF_CHECK_IN' else 'SELF_CHECK_OUT' end;

  if p_occurred_at > now() + interval '10 minutes' then
    insert into public.scan_submissions (id, request_type, employee_id, occurred_at, outcome, message, device_id, device_info, submitted_by)
    values (p_event_id, v_type, v_employee_id, p_occurred_at, 'REJECTED_INVALID',
            'The timestamp is in the future. Check the date and time settings of the device.', p_device_id, p_device_info, auth.uid());
    return public._submission_result(p_event_id, false);
  end if;

  select * into v_employee from public.employees where id = v_employee_id for update;
  if v_employee.status = 'ARCHIVED' then
    raise exception 'Your employee record is archived.' using errcode = 'P0001';
  end if;
  if v_employee.status = 'TEMPORARILY_INACTIVE' then
    update public.employees set status = 'ACTIVE', status_changed_at = now() where id = v_employee.id;
    perform public._audit('EMPLOYEE_AUTO_REACTIVATED', 'employee', v_employee.id::text,
      format('%s was automatically reactivated by registering personal attendance.', v_employee.full_name),
      jsonb_build_object('previous_status', 'TEMPORARILY_INACTIVE', 'new_status', 'ACTIVE', 'event_id', p_event_id));
  end if;

  select * into v_result from public._apply_attendance(
    v_employee_id, p_action, p_event_id, p_occurred_at, 'ADMIN_SELF', null, p_device_id, p_device_info, p_session_id);

  insert into public.scan_submissions (id, request_type, employee_id, occurred_at, outcome, message, session_id, device_id, device_info, submitted_by)
  values (p_event_id, v_type, v_employee_id, p_occurred_at, v_result.outcome, v_result.message, v_result.session_id, p_device_id, p_device_info, auth.uid());

  if v_result.outcome in ('CHECK_IN', 'CHECK_OUT') then
    perform public._audit('ADMIN_SELF_' || v_result.outcome::text, 'attendance_session', v_result.session_id::text,
      v_result.message, jsonb_build_object('event_id', p_event_id, 'occurred_at', p_occurred_at));
  end if;

  return public._submission_result(p_event_id, false);
end;
$$;

-- -----------------------------------------------------------------------------
-- RPC: manual attendance for any employee (administrator, audited)
-- -----------------------------------------------------------------------------
create or replace function public.admin_manual_attendance(
  p_event_id    uuid,
  p_employee_id uuid,
  p_action      text,
  p_occurred_at timestamptz,
  p_reason      text
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_employee public.employees;
  v_result   record;
  v_type     text;
begin
  perform public._require_admin();
  if p_action not in ('CHECK_IN', 'CHECK_OUT') then
    raise exception 'Action must be CHECK_IN or CHECK_OUT.' using errcode = '22023';
  end if;
  if coalesce(char_length(btrim(p_reason)), 0) < 3 then
    raise exception 'A reason of at least 3 characters is required for manual attendance.' using errcode = '22023';
  end if;
  if p_occurred_at is null or p_occurred_at > now() + interval '1 minute' then
    raise exception 'Manual attendance cannot be registered in the future.' using errcode = '22023';
  end if;

  perform pg_advisory_xact_lock(hashtextextended(p_event_id::text, 0));
  if exists (select 1 from public.scan_submissions where id = p_event_id) then
    return public._submission_result(p_event_id, true);
  end if;

  select * into v_employee from public.employees where id = p_employee_id for update;
  if not found then
    raise exception 'Employee not found.' using errcode = 'P0002';
  end if;
  if v_employee.status = 'ARCHIVED' then
    raise exception 'Attendance cannot be registered for an archived employee.' using errcode = 'P0001';
  end if;

  v_type := case p_action when 'CHECK_IN' then 'MANUAL_CHECK_IN' else 'MANUAL_CHECK_OUT' end;
  select * into v_result from public._apply_attendance(
    p_employee_id, p_action, p_event_id, p_occurred_at, 'ADMIN_MANUAL', null, 'web-dashboard', null, null);

  insert into public.scan_submissions (id, request_type, employee_id, occurred_at, outcome, message, session_id, device_id, submitted_by)
  values (p_event_id, v_type, p_employee_id, p_occurred_at, v_result.outcome, v_result.message, v_result.session_id, 'web-dashboard', auth.uid());

  perform public._audit('MANUAL_' || p_action, 'attendance_session', coalesce(v_result.session_id::text, ''),
    format('Manual %s for %s at %s: %s', lower(replace(p_action, '_', '-')), v_employee.full_name,
           to_char(p_occurred_at at time zone public.app_timezone(), 'YYYY-MM-DD HH24:MI'), v_result.message),
    jsonb_build_object('event_id', p_event_id, 'reason', p_reason, 'outcome', v_result.outcome));

  return public._submission_result(p_event_id, false);
end;
$$;

-- -----------------------------------------------------------------------------
-- RPC: read-only attendance status ("Check Attendance Status")
-- Declared STABLE: PostgreSQL forbids any data modification inside it.
-- -----------------------------------------------------------------------------
create or replace function public.get_attendance_status(p_tag_uid text, p_day date default null)
returns jsonb
language plpgsql
stable
security definer
set search_path = public
as $$
declare
  v_uid      text := public.normalize_tag_uid(p_tag_uid);
  v_employee public.employees;
  v_day      date := coalesce(p_day, public.local_date(now()));
  v_sessions jsonb;
  v_open     public.attendance_sessions;
  v_status   text;
  v_message  text;
begin
  perform public._require_staff();

  select e.* into v_employee
    from public.nfc_tags t join public.employees e on e.id = t.employee_id
   where t.uid = v_uid and not t.retired;

  if not found then
    return jsonb_build_object('found', false, 'message', 'Unknown or unassigned NFC tag. No employee is linked to this tag.');
  end if;

  select coalesce(jsonb_agg(jsonb_build_object(
           'session_id', s.id, 'status', s.status,
           'check_in_at', s.check_in_at, 'check_out_at', s.check_out_at,
           'check_in_time', public.format_local_time(s.check_in_at),
           'check_out_time', case when s.check_out_at is null then null else public.format_local_time(s.check_out_at) end,
           'notes', (select coalesce(jsonb_agg(n.body order by n.created_at), '[]'::jsonb) from public.attendance_notes n where n.session_id = s.id)
         ) order by s.check_in_at), '[]'::jsonb)
    into v_sessions
    from public.attendance_sessions s
   where s.employee_id = v_employee.id and public.local_date(s.check_in_at) = v_day;

  select * into v_open from public.attendance_sessions where employee_id = v_employee.id and status = 'OPEN';

  if jsonb_array_length(v_sessions) = 0 then
    v_status := 'NO_ACTIVITY';
    v_message := 'No attendance activity recorded today.';
  elsif v_open.id is not null and public.local_date(v_open.check_in_at) = v_day then
    v_status := 'CHECKED_IN';
    v_message := format('Checked in at %s. No check-out recorded.', public.format_local_time(v_open.check_in_at));
  else
    v_status := 'COMPLETED';
    v_message := 'Attendance sessions recorded today are listed below.';
  end if;

  return jsonb_build_object(
    'found', true,
    'employee_id', v_employee.id,
    'employee_code', v_employee.employee_code,
    'employee_name', v_employee.full_name,
    'employee_status', v_employee.status,
    'day', v_day,
    'status', v_status,
    'message', v_message,
    'sessions', v_sessions
  );
end;
$$;

-- -----------------------------------------------------------------------------
-- RPC: session corrections (administrator, audited, original values preserved)
-- -----------------------------------------------------------------------------
create or replace function public.admin_correct_session(
  p_session_id   uuid,
  p_check_out_at timestamptz,
  p_reason       text,
  p_check_in_at  timestamptz default null
)
returns public.attendance_sessions
language plpgsql
security definer
set search_path = public
as $$
declare
  v_old  public.attendance_sessions;
  v_new  public.attendance_sessions;
  v_in   timestamptz;
  v_name text;
begin
  perform public._require_admin();
  if coalesce(char_length(btrim(p_reason)), 0) < 3 then
    raise exception 'A reason of at least 3 characters is required for a correction.' using errcode = '22023';
  end if;

  select * into v_old from public.attendance_sessions where id = p_session_id for update;
  if not found then
    raise exception 'Attendance session not found.' using errcode = 'P0002';
  end if;

  v_in := coalesce(p_check_in_at, v_old.check_in_at);
  if p_check_out_at is null then
    raise exception 'A check-out time is required.' using errcode = '22023';
  end if;
  if p_check_out_at <= v_in then
    raise exception 'The check-out time must be later than the check-in time.' using errcode = '22023';
  end if;
  if p_check_out_at > now() then
    raise exception 'The check-out time cannot be in the future.' using errcode = '22023';
  end if;
  if exists (
    select 1 from public.attendance_sessions o
     where o.employee_id = v_old.employee_id and o.id <> v_old.id
       and o.check_in_at < p_check_out_at
       and coalesce(o.check_out_at, o.check_in_at) > v_in
  ) then
    raise exception 'The corrected times overlap with another attendance session of this employee.' using errcode = '23P01';
  end if;

  update public.attendance_sessions
     set check_in_at = v_in,
         check_out_at = p_check_out_at,
         status = 'CORRECTED',
         check_out_source = 'ADMIN_MANUAL',
         check_out_event_id = null,
         resolved_at = now(),
         resolved_by = auth.uid()
   where id = p_session_id
  returning * into v_new;

  insert into public.attendance_corrections (session_id, correction_type, old_status, new_status,
      old_check_in_at, new_check_in_at, old_check_out_at, new_check_out_at, reason, corrected_by, corrected_by_email)
  values (p_session_id, 'SET_CHECK_OUT', v_old.status, 'CORRECTED',
      v_old.check_in_at, v_in, v_old.check_out_at, p_check_out_at, btrim(p_reason), auth.uid(), public._actor_email());

  select full_name into v_name from public.employees where id = v_old.employee_id;
  perform public._audit('ATTENDANCE_CORRECTED', 'attendance_session', p_session_id::text,
    format('Attendance session of %s corrected. Check-out set to %s.', v_name,
           to_char(p_check_out_at at time zone public.app_timezone(), 'YYYY-MM-DD HH24:MI')),
    jsonb_build_object('reason', p_reason,
      'old', jsonb_build_object('status', v_old.status, 'check_in_at', v_old.check_in_at, 'check_out_at', v_old.check_out_at),
      'new', jsonb_build_object('status', v_new.status, 'check_in_at', v_new.check_in_at, 'check_out_at', v_new.check_out_at)));

  return v_new;
end;
$$;

create or replace function public.admin_resolve_without_checkout(p_session_id uuid, p_reason text)
returns public.attendance_sessions
language plpgsql
security definer
set search_path = public
as $$
declare
  v_old  public.attendance_sessions;
  v_new  public.attendance_sessions;
  v_name text;
begin
  perform public._require_admin();
  if coalesce(char_length(btrim(p_reason)), 0) < 3 then
    raise exception 'A reason of at least 3 characters is required.' using errcode = '22023';
  end if;

  select * into v_old from public.attendance_sessions where id = p_session_id for update;
  if not found then
    raise exception 'Attendance session not found.' using errcode = 'P0002';
  end if;
  if v_old.status <> 'INCOMPLETE' then
    raise exception 'Only incomplete sessions can be resolved without a check-out.' using errcode = 'P0001';
  end if;

  update public.attendance_sessions
     set status = 'RESOLVED_NO_CHECKOUT', resolved_at = now(), resolved_by = auth.uid()
   where id = p_session_id
  returning * into v_new;

  insert into public.attendance_corrections (session_id, correction_type, old_status, new_status,
      old_check_in_at, new_check_in_at, old_check_out_at, new_check_out_at, reason, corrected_by, corrected_by_email)
  values (p_session_id, 'RESOLVE_NO_CHECKOUT', v_old.status, 'RESOLVED_NO_CHECKOUT',
      v_old.check_in_at, v_old.check_in_at, null, null, btrim(p_reason), auth.uid(), public._actor_email());

  select full_name into v_name from public.employees where id = v_old.employee_id;
  perform public._audit('ATTENDANCE_RESOLVED_NO_CHECKOUT', 'attendance_session', p_session_id::text,
    format('Incomplete session of %s reviewed and resolved without a check-out time.', v_name),
    jsonb_build_object('reason', p_reason));

  return v_new;
end;
$$;

create or replace function public.admin_add_session_note(p_session_id uuid, p_body text)
returns public.attendance_notes
language plpgsql
security definer
set search_path = public
as $$
declare
  v_note public.attendance_notes;
begin
  perform public._require_admin();
  if coalesce(char_length(btrim(p_body)), 0) = 0 then
    raise exception 'The note cannot be empty.' using errcode = '22023';
  end if;
  if not exists (select 1 from public.attendance_sessions where id = p_session_id) then
    raise exception 'Attendance session not found.' using errcode = 'P0002';
  end if;
  insert into public.attendance_notes (session_id, note_type, body, created_by)
  values (p_session_id, 'ADMIN', btrim(p_body), auth.uid())
  returning * into v_note;
  perform public._audit('ATTENDANCE_NOTE_ADDED', 'attendance_session', p_session_id::text,
    'Administrative note added to attendance session.', jsonb_build_object('note', p_body));
  return v_note;
end;
$$;

-- -----------------------------------------------------------------------------
-- RPC: employee management
-- -----------------------------------------------------------------------------
create or replace function public.admin_save_employee(
  p_id            uuid,
  p_employee_code text,
  p_full_name     text,
  p_notes         text default null
)
returns public.employees
language plpgsql
security definer
set search_path = public
as $$
declare
  v_old public.employees;
  v_new public.employees;
  v_code text := btrim(coalesce(p_employee_code, ''));
  v_name text := regexp_replace(btrim(coalesce(p_full_name, '')), '\s+', ' ', 'g');
begin
  perform public._require_admin();
  if v_code !~ '^[A-Za-z0-9][A-Za-z0-9_-]{0,31}$' then
    raise exception 'Employee ID must be 1 to 32 characters: letters, digits, hyphen or underscore.' using errcode = '22023';
  end if;
  if char_length(v_name) < 2 or char_length(v_name) > 120 then
    raise exception 'Full name must be between 2 and 120 characters.' using errcode = '22023';
  end if;
  if exists (select 1 from public.employees where lower(employee_code) = lower(v_code) and id is distinct from p_id) then
    raise exception 'Employee ID % is already in use.', v_code using errcode = '23505';
  end if;

  if p_id is null then
    insert into public.employees (employee_code, full_name, notes)
    values (v_code, v_name, nullif(btrim(p_notes), ''))
    returning * into v_new;
    perform public._audit('EMPLOYEE_CREATED', 'employee', v_new.id::text,
      format('Employee %s (%s) created.', v_new.full_name, v_new.employee_code), to_jsonb(v_new));
  else
    select * into v_old from public.employees where id = p_id for update;
    if not found then
      raise exception 'Employee not found.' using errcode = 'P0002';
    end if;
    update public.employees
       set employee_code = v_code, full_name = v_name, notes = nullif(btrim(p_notes), '')
     where id = p_id
    returning * into v_new;
    perform public._audit('EMPLOYEE_UPDATED', 'employee', v_new.id::text,
      format('Employee %s (%s) updated.', v_new.full_name, v_new.employee_code),
      jsonb_build_object('old', to_jsonb(v_old), 'new', to_jsonb(v_new)));
  end if;
  return v_new;
end;
$$;

create or replace function public.admin_set_employee_status(
  p_id     uuid,
  p_status public.employee_status,
  p_reason text default null
)
returns public.employees
language plpgsql
security definer
set search_path = public
as $$
declare
  v_old public.employees;
  v_new public.employees;
  v_action text;
begin
  perform public._require_admin();
  select * into v_old from public.employees where id = p_id for update;
  if not found then
    raise exception 'Employee not found.' using errcode = 'P0002';
  end if;
  if v_old.status = p_status then
    return v_old;
  end if;

  update public.employees set status = p_status, status_changed_at = now() where id = p_id returning * into v_new;

  v_action := case p_status
    when 'ACTIVE' then 'EMPLOYEE_ACTIVATED'
    when 'TEMPORARILY_INACTIVE' then 'EMPLOYEE_DEACTIVATED'
    else 'EMPLOYEE_ARCHIVED' end;

  perform public._audit(v_action, 'employee', p_id::text,
    format('Employee %s status changed from %s to %s.', v_new.full_name,
           replace(initcap(replace(v_old.status::text, '_', ' ')), ' ', ' '),
           replace(initcap(replace(p_status::text, '_', ' ')), ' ', ' ')),
    jsonb_build_object('previous_status', v_old.status, 'new_status', p_status, 'reason', p_reason));
  return v_new;
end;
$$;

-- -----------------------------------------------------------------------------
-- RPC: NFC tag management
-- -----------------------------------------------------------------------------
create or replace function public.admin_register_tag(p_uid text, p_label text default null)
returns public.nfc_tags
language plpgsql
security definer
set search_path = public
as $$
declare
  v_uid text := public.normalize_tag_uid(p_uid);
  v_tag public.nfc_tags;
begin
  perform public._require_admin();
  if v_uid !~ '^[0-9A-F]{8,32}$' then
    raise exception 'Invalid NFC tag UID. Expected 4 to 16 bytes in hexadecimal.' using errcode = '22023';
  end if;
  insert into public.nfc_tags (uid, label) values (v_uid, nullif(btrim(p_label), ''))
  on conflict (uid) do update set label = coalesce(excluded.label, public.nfc_tags.label), retired = false
  returning * into v_tag;
  perform public._audit('TAG_REGISTERED', 'nfc_tag', v_tag.id::text, format('NFC tag %s registered.', v_uid), to_jsonb(v_tag));
  return v_tag;
end;
$$;

create or replace function public._unassign_tag_internal(p_tag public.nfc_tags, p_reason text)
returns void
language plpgsql
security definer
set search_path = public
as $$
begin
  update public.tag_assignment_history
     set unassigned_at = now(), unassigned_by = auth.uid(), end_reason = p_reason
   where tag_id = p_tag.id and employee_id = p_tag.employee_id and unassigned_at is null;
  update public.nfc_tags set employee_id = null, assigned_at = null where id = p_tag.id;
end;
$$;

create or replace function public.admin_assign_tag(p_employee_id uuid, p_uid text, p_reason text default null)
returns public.nfc_tags
language plpgsql
security definer
set search_path = public
as $$
declare
  v_uid      text := public.normalize_tag_uid(p_uid);
  v_employee public.employees;
  v_tag      public.nfc_tags;
  v_old_tag  public.nfc_tags;
begin
  perform public._require_admin();
  if v_uid !~ '^[0-9A-F]{8,32}$' then
    raise exception 'Invalid NFC tag UID. Expected 4 to 16 bytes in hexadecimal.' using errcode = '22023';
  end if;
  select * into v_employee from public.employees where id = p_employee_id for update;
  if not found then
    raise exception 'Employee not found.' using errcode = 'P0002';
  end if;
  if v_employee.status = 'ARCHIVED' then
    raise exception 'An NFC tag cannot be assigned to an archived employee.' using errcode = 'P0001';
  end if;

  insert into public.nfc_tags (uid) values (v_uid) on conflict (uid) do nothing;
  select * into v_tag from public.nfc_tags where uid = v_uid for update;

  if v_tag.employee_id = p_employee_id then
    return v_tag;
  end if;
  if v_tag.employee_id is not null then
    raise exception 'This NFC tag is already assigned to another employee. Unassign it first.' using errcode = '23505';
  end if;

  select * into v_old_tag from public.nfc_tags where employee_id = p_employee_id for update;
  if found then
    perform public._unassign_tag_internal(v_old_tag, coalesce(nullif(btrim(p_reason), ''), 'Replaced by tag ' || v_uid));
    perform public._audit('TAG_REPLACED', 'employee', p_employee_id::text,
      format('NFC tag of %s replaced: %s -> %s.', v_employee.full_name, v_old_tag.uid, v_uid),
      jsonb_build_object('old_tag_uid', v_old_tag.uid, 'new_tag_uid', v_uid, 'reason', p_reason));
  end if;

  update public.nfc_tags set employee_id = p_employee_id, assigned_at = now(), retired = false
   where id = v_tag.id returning * into v_tag;
  insert into public.tag_assignment_history (tag_id, tag_uid, employee_id, assigned_by)
  values (v_tag.id, v_tag.uid, p_employee_id, auth.uid());

  update public.unknown_tag_scans
     set acknowledged = true, acknowledged_by = auth.uid(), acknowledged_at = now()
   where uid = v_uid and not acknowledged;

  perform public._audit('TAG_ASSIGNED', 'employee', p_employee_id::text,
    format('NFC tag %s assigned to %s.', v_uid, v_employee.full_name),
    jsonb_build_object('tag_uid', v_uid, 'reason', p_reason));
  return v_tag;
end;
$$;

create or replace function public.admin_unassign_tag(p_employee_id uuid, p_reason text default null)
returns void
language plpgsql
security definer
set search_path = public
as $$
declare
  v_tag  public.nfc_tags;
  v_name text;
begin
  perform public._require_admin();
  select * into v_tag from public.nfc_tags where employee_id = p_employee_id for update;
  if not found then
    raise exception 'This employee has no assigned NFC tag.' using errcode = 'P0002';
  end if;
  select full_name into v_name from public.employees where id = p_employee_id;
  perform public._unassign_tag_internal(v_tag, coalesce(nullif(btrim(p_reason), ''), 'Unassigned by administrator'));
  perform public._audit('TAG_UNASSIGNED', 'employee', p_employee_id::text,
    format('NFC tag %s unassigned from %s.', v_tag.uid, v_name),
    jsonb_build_object('tag_uid', v_tag.uid, 'reason', p_reason));
end;
$$;

create or replace function public.admin_set_tag_retired(p_tag_id uuid, p_retired boolean)
returns public.nfc_tags
language plpgsql
security definer
set search_path = public
as $$
declare
  v_tag public.nfc_tags;
begin
  perform public._require_admin();
  select * into v_tag from public.nfc_tags where id = p_tag_id for update;
  if not found then
    raise exception 'NFC tag not found.' using errcode = 'P0002';
  end if;
  if p_retired and v_tag.employee_id is not null then
    raise exception 'Unassign the tag before retiring it.' using errcode = 'P0001';
  end if;
  update public.nfc_tags set retired = p_retired where id = p_tag_id returning * into v_tag;
  perform public._audit(case when p_retired then 'TAG_RETIRED' else 'TAG_RESTORED' end, 'nfc_tag', p_tag_id::text,
    format('NFC tag %s %s.', v_tag.uid, case when p_retired then 'retired' else 'restored' end), '{}'::jsonb);
  return v_tag;
end;
$$;

create or replace function public.admin_acknowledge_unknown_scan(p_id uuid)
returns void
language plpgsql
security definer
set search_path = public
as $$
begin
  perform public._require_admin();
  update public.unknown_tag_scans
     set acknowledged = true, acknowledged_by = auth.uid(), acknowledged_at = now()
   where id = p_id and not acknowledged;
end;
$$;

-- -----------------------------------------------------------------------------
-- RPC: settings
-- -----------------------------------------------------------------------------
create or replace function public.admin_update_setting(p_key text, p_value jsonb)
returns public.app_settings
language plpgsql
security definer
set search_path = public
as $$
declare
  v_old public.app_settings;
  v_new public.app_settings;
  v_int integer;
begin
  perform public._require_admin();
  select * into v_old from public.app_settings where key = p_key for update;
  if not found then
    raise exception 'Unknown setting: %', p_key using errcode = 'P0002';
  end if;

  if p_key = 'timezone' then
    if jsonb_typeof(p_value) <> 'string' or not exists (select 1 from pg_timezone_names where name = p_value #>> '{}') then
      raise exception 'Invalid time zone name.' using errcode = '22023';
    end if;
  else
    if jsonb_typeof(p_value) <> 'number' then
      raise exception 'Setting % must be a whole number.', p_key using errcode = '22023';
    end if;
    v_int := (p_value #>> '{}')::numeric::integer;
    if (p_key = 'min_checkout_interval_minutes' and (v_int < 1 or v_int > 240))
       or (p_key = 'incomplete_session_after_hours' and (v_int < 1 or v_int > 72))
       or (p_key = 'sync_interval_minutes' and (v_int < 15 or v_int > 1440))
       or (p_key = 'sync_history_days' and (v_int < 1 or v_int > 365))
       or (p_key = 'feedback_dismiss_seconds' and (v_int < 1 or v_int > 30)) then
      raise exception 'Value % is outside the allowed range for %.', v_int, p_key using errcode = '22023';
    end if;
    p_value := to_jsonb(v_int);
  end if;

  update public.app_settings set value = p_value, updated_at = now(), updated_by = auth.uid()
   where key = p_key returning * into v_new;
  perform public._audit('SETTING_CHANGED', 'app_setting', p_key,
    format('Setting %s changed from %s to %s.', p_key, v_old.value::text, p_value::text),
    jsonb_build_object('old', v_old.value, 'new', p_value));
  return v_new;
end;
$$;

-- -----------------------------------------------------------------------------
-- RPC: role management. Run grant_app_role from the Supabase SQL editor for the
-- first administrator; afterwards administrators can call it from the dashboard.
-- -----------------------------------------------------------------------------
create or replace function public.grant_app_role(p_email text, p_role public.app_role, p_employee_code text default null)
returns public.user_roles
language plpgsql
security definer
set search_path = public
as $$
declare
  v_user_id uuid;
  v_employee_id uuid;
  v_row public.user_roles;
begin
  if not public.is_admin() and auth.uid() is not null then
    raise exception 'Administrator permission is required for this operation.' using errcode = '42501';
  end if;
  select id into v_user_id from auth.users where lower(email) = lower(btrim(p_email));
  if v_user_id is null then
    raise exception 'No Supabase Auth user exists with email %. Create the user first.', p_email using errcode = 'P0002';
  end if;
  if p_employee_code is not null then
    select id into v_employee_id from public.employees where lower(employee_code) = lower(btrim(p_employee_code));
    if v_employee_id is null then
      raise exception 'Employee ID % not found.', p_employee_code using errcode = 'P0002';
    end if;
  end if;
  insert into public.user_roles (user_id, role, employee_id) values (v_user_id, p_role, v_employee_id)
  on conflict (user_id) do update set role = excluded.role, employee_id = excluded.employee_id
  returning * into v_row;
  perform public._audit('ROLE_GRANTED', 'user', v_user_id::text,
    format('Role %s granted to %s.', p_role, p_email), jsonb_build_object('employee_code', p_employee_code));
  return v_row;
end;
$$;

create or replace function public.revoke_app_role(p_user_id uuid)
returns void
language plpgsql
security definer
set search_path = public
as $$
begin
  perform public._require_admin();
  if p_user_id = auth.uid() then
    raise exception 'You cannot remove your own role.' using errcode = 'P0001';
  end if;
  delete from public.user_roles where user_id = p_user_id;
  perform public._audit('ROLE_REVOKED', 'user', p_user_id::text, 'Application role revoked.', '{}'::jsonb);
end;
$$;

-- Information about the signed-in user (used by both clients after login).
create or replace function public.whoami()
returns jsonb
language sql
stable
security definer
set search_path = public
as $$
  select jsonb_build_object(
    'user_id', auth.uid(),
    'email', public._actor_email(),
    'role', r.role,
    'employee_id', r.employee_id,
    'employee_name', e.full_name,
    'employee_code', e.employee_code
  )
  from (select 1) d
  left join public.user_roles r on r.user_id = auth.uid()
  left join public.employees e on e.id = r.employee_id;
$$;

-- Administrator list of application users.
create or replace function public.admin_list_users()
returns table (user_id uuid, email text, role public.app_role, employee_id uuid, employee_name text, created_at timestamptz)
language plpgsql
stable
security definer
set search_path = public
as $$
begin
  perform public._require_admin();
  return query
    select r.user_id, u.email::text, r.role, r.employee_id, e.full_name, r.created_at
      from public.user_roles r
      join auth.users u on u.id = r.user_id
      left join public.employees e on e.id = r.employee_id
     order by u.email;
end;
$$;
