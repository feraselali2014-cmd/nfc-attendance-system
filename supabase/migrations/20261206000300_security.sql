-- =============================================================================
-- NFC Attendance Management System
-- Migration 0300: Row Level Security, privileges, reporting view, Realtime
-- =============================================================================

-- -----------------------------------------------------------------------------
-- Row Level Security: enabled on every table
-- -----------------------------------------------------------------------------
alter table public.employees              enable row level security;
alter table public.user_roles             enable row level security;
alter table public.nfc_tags               enable row level security;
alter table public.tag_assignment_history enable row level security;
alter table public.unknown_tag_scans      enable row level security;
alter table public.attendance_sessions    enable row level security;
alter table public.attendance_events      enable row level security;
alter table public.scan_submissions       enable row level security;
alter table public.attendance_notes       enable row level security;
alter table public.attendance_corrections enable row level security;
alter table public.audit_logs             enable row level security;
alter table public.app_settings           enable row level security;

-- Read access: staff (ADMIN and DEVICE accounts) may read operational data.
create policy employees_select_staff on public.employees for select to authenticated using (public.is_staff());
create policy nfc_tags_select_staff on public.nfc_tags for select to authenticated using (public.is_staff());
create policy tag_history_select_admin on public.tag_assignment_history for select to authenticated using (public.is_admin());
create policy unknown_scans_select_staff on public.unknown_tag_scans for select to authenticated using (public.is_staff());
create policy sessions_select_staff on public.attendance_sessions for select to authenticated using (public.is_staff());
create policy events_select_staff on public.attendance_events for select to authenticated using (public.is_staff());
create policy submissions_select_admin on public.scan_submissions for select to authenticated using (public.is_admin());
create policy submissions_select_own on public.scan_submissions for select to authenticated using (submitted_by = auth.uid());
create policy notes_select_staff on public.attendance_notes for select to authenticated using (public.is_staff());
create policy corrections_select_staff on public.attendance_corrections for select to authenticated using (public.is_staff());
create policy settings_select_staff on public.app_settings for select to authenticated using (public.is_staff());
create policy audit_select_admin on public.audit_logs for select to authenticated using (public.is_admin());
create policy user_roles_select_self on public.user_roles for select to authenticated using (user_id = auth.uid() or public.is_admin());

-- No INSERT / UPDATE / DELETE policies exist on purpose: every write goes
-- through the validated SECURITY DEFINER functions in migration 0200.

-- -----------------------------------------------------------------------------
-- Table privileges (defence in depth on top of RLS)
-- -----------------------------------------------------------------------------
revoke all on all tables in schema public from anon;
revoke insert, update, delete, truncate, references, trigger on all tables in schema public from authenticated;
grant select on all tables in schema public to authenticated;

-- -----------------------------------------------------------------------------
-- Function privileges
-- -----------------------------------------------------------------------------
revoke execute on all functions in schema public from public;
revoke execute on all functions in schema public from anon;

grant execute on function public.current_app_role() to authenticated;
grant execute on function public.is_admin() to authenticated;
grant execute on function public.is_staff() to authenticated;
grant execute on function public.get_setting_int(text, integer) to authenticated;
grant execute on function public.app_timezone() to authenticated;
grant execute on function public.local_date(timestamptz) to authenticated;
grant execute on function public.format_local_time(timestamptz) to authenticated;
grant execute on function public.normalize_tag_uid(text) to authenticated;
grant execute on function public.missing_checkout_note_text() to authenticated;
grant execute on function public.detect_incomplete_sessions(timestamptz) to authenticated;
grant execute on function public.submit_scan(uuid, text, timestamptz, text, text, uuid) to authenticated;
grant execute on function public.admin_self_attendance(uuid, text, timestamptz, text, text, uuid) to authenticated;
grant execute on function public.admin_manual_attendance(uuid, uuid, text, timestamptz, text) to authenticated;
grant execute on function public.get_attendance_status(text, date) to authenticated;
grant execute on function public.admin_correct_session(uuid, timestamptz, text, timestamptz) to authenticated;
grant execute on function public.admin_resolve_without_checkout(uuid, text) to authenticated;
grant execute on function public.admin_add_session_note(uuid, text) to authenticated;
grant execute on function public.admin_save_employee(uuid, text, text, text) to authenticated;
grant execute on function public.admin_set_employee_status(uuid, public.employee_status, text) to authenticated;
grant execute on function public.admin_register_tag(text, text) to authenticated;
grant execute on function public.admin_assign_tag(uuid, text, text) to authenticated;
grant execute on function public.admin_unassign_tag(uuid, text) to authenticated;
grant execute on function public.admin_set_tag_retired(uuid, boolean) to authenticated;
grant execute on function public.admin_acknowledge_unknown_scan(uuid) to authenticated;
grant execute on function public.admin_update_setting(text, jsonb) to authenticated;
grant execute on function public.grant_app_role(text, public.app_role, text) to authenticated;
grant execute on function public.revoke_app_role(uuid) to authenticated;
grant execute on function public.whoami() to authenticated;
grant execute on function public.admin_list_users() to authenticated;
-- Internal helpers (_apply_attendance, _flag_session_incomplete, _audit, ...) stay private.

-- Functions created later in this schema must not become callable by anon by default.
alter default privileges in schema public revoke execute on functions from public;
alter default privileges in schema public revoke execute on functions from anon;

-- -----------------------------------------------------------------------------
-- Reporting view (respects the caller's RLS through security_invoker)
-- Worked minutes are only calculated for COMPLETED and CORRECTED sessions.
-- -----------------------------------------------------------------------------
create or replace view public.v_attendance_report
with (security_invoker = true)
as
select
  s.id                as session_id,
  s.employee_id,
  e.employee_code,
  e.full_name,
  e.status            as employee_status,
  s.status            as session_status,
  (s.check_in_at at time zone public.app_timezone())::date as work_date,
  s.check_in_at,
  s.check_out_at,
  s.check_in_source,
  s.check_out_source,
  case when s.status in ('COMPLETED', 'CORRECTED')
       then round(extract(epoch from (s.check_out_at - s.check_in_at)) / 60.0)::integer
  end                 as worked_minutes,
  (s.status in ('INCOMPLETE', 'RESOLVED_NO_CHECKOUT')
     or exists (select 1 from public.attendance_notes n where n.session_id = s.id and n.note_type = 'MISSING_CHECKOUT_AUTO'))
                      as had_missing_checkout,
  (select string_agg(n.body, ' | ' order by n.created_at) from public.attendance_notes n where n.session_id = s.id) as notes,
  s.updated_at
from public.attendance_sessions s
join public.employees e on e.id = s.employee_id;

comment on view public.v_attendance_report is 'One row per attendance session with local work date and worked minutes. Incomplete sessions have no worked minutes.';
grant select on public.v_attendance_report to authenticated;

-- -----------------------------------------------------------------------------
-- Supabase Realtime (dashboard live updates)
-- -----------------------------------------------------------------------------
do $$
begin
  if exists (select 1 from pg_publication where pubname = 'supabase_realtime') then
    alter publication supabase_realtime add table
      public.attendance_sessions, public.employees, public.nfc_tags, public.unknown_tag_scans, public.app_settings;
  end if;
end;
$$;
