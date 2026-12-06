-- =============================================================================
-- NFC Attendance Management System
-- Migration 0100: Core schema (tables, types, indexes, integrity triggers)
-- Target: Supabase (PostgreSQL 15+)
-- =============================================================================

create extension if not exists pgcrypto;

-- -----------------------------------------------------------------------------
-- Enumerated types
-- -----------------------------------------------------------------------------
create type public.employee_status as enum ('ACTIVE', 'TEMPORARILY_INACTIVE', 'ARCHIVED');

create type public.session_status as enum (
  'OPEN',                  -- checked in, no check-out yet, still within the allowed window
  'COMPLETED',             -- checked in and checked out using NFC or the admin self-service buttons
  'INCOMPLETE',            -- check-out was never recorded; flagged automatically
  'CORRECTED',             -- an administrator entered the missing check-out time
  'RESOLVED_NO_CHECKOUT'   -- an administrator reviewed it and confirmed there is no valid check-out
);

create type public.attendance_event_type as enum ('CHECK_IN', 'CHECK_OUT');

create type public.event_source as enum ('NFC', 'ADMIN_SELF', 'ADMIN_MANUAL');

create type public.scan_outcome as enum (
  'CHECK_IN',
  'CHECK_OUT',
  'IGNORED_TOO_SOON',
  'UNKNOWN_TAG',
  'EMPLOYEE_ARCHIVED',
  'REJECTED_OUT_OF_ORDER',
  'REJECTED_INVALID'
);

create type public.app_role as enum ('ADMIN', 'DEVICE');

-- -----------------------------------------------------------------------------
-- Employees
-- -----------------------------------------------------------------------------
create table public.employees (
  id                uuid primary key default gen_random_uuid(),
  employee_code     text not null unique
                    check (employee_code ~ '^[A-Za-z0-9][A-Za-z0-9_-]{0,31}$'),
  full_name         text not null check (char_length(btrim(full_name)) between 2 and 120),
  status            public.employee_status not null default 'ACTIVE',
  notes             text check (notes is null or char_length(notes) <= 2000),
  status_changed_at timestamptz not null default now(),
  created_at        timestamptz not null default now(),
  updated_at        timestamptz not null default now(),
  version           integer not null default 1
);
comment on table public.employees is 'Employees. Records are never deleted; use the ARCHIVED status instead.';
comment on column public.employees.employee_code is 'Unique internal Employee ID shown to administrators (for example EMP-001).';
create index employees_status_idx on public.employees (status);
create index employees_updated_at_idx on public.employees (updated_at);
create index employees_full_name_idx on public.employees (lower(full_name));

-- -----------------------------------------------------------------------------
-- Application roles (links Supabase Auth users to roles and to an employee)
-- -----------------------------------------------------------------------------
create table public.user_roles (
  user_id     uuid primary key references auth.users (id) on delete cascade,
  role        public.app_role not null,
  employee_id uuid unique references public.employees (id),
  created_at  timestamptz not null default now(),
  updated_at  timestamptz not null default now()
);
comment on table public.user_roles is 'Role of each Supabase Auth user. ADMIN = full management. DEVICE = attendance terminal account. An ADMIN may be linked to an employee record for personal attendance.';

-- -----------------------------------------------------------------------------
-- NFC tags
-- -----------------------------------------------------------------------------
create table public.nfc_tags (
  id          uuid primary key default gen_random_uuid(),
  uid         text not null unique check (uid ~ '^[0-9A-F]{8,32}$'),
  label       text check (label is null or char_length(label) <= 80),
  employee_id uuid references public.employees (id),
  assigned_at timestamptz,
  retired     boolean not null default false,
  created_at  timestamptz not null default now(),
  updated_at  timestamptz not null default now(),
  version     integer not null default 1,
  constraint nfc_tags_assignment_consistency check ((employee_id is null) = (assigned_at is null)),
  constraint nfc_tags_retired_unassigned check (not retired or employee_id is null)
);
comment on table public.nfc_tags is 'Physical NFC tags (NTAG215). The UID identifies a tag but is NOT cryptographic proof of identity; UIDs can be cloned.';
comment on column public.nfc_tags.uid is 'Normalised tag UID: uppercase hexadecimal without separators (NTAG215 UIDs are 7 bytes = 14 hex characters).';
create unique index nfc_tags_one_tag_per_employee on public.nfc_tags (employee_id) where employee_id is not null;
create index nfc_tags_updated_at_idx on public.nfc_tags (updated_at);

create table public.tag_assignment_history (
  id              uuid primary key default gen_random_uuid(),
  tag_id          uuid not null references public.nfc_tags (id),
  tag_uid         text not null,
  employee_id     uuid not null references public.employees (id),
  assigned_at     timestamptz not null default now(),
  assigned_by     uuid,
  unassigned_at   timestamptz,
  unassigned_by   uuid,
  end_reason      text,
  created_at      timestamptz not null default now(),
  updated_at      timestamptz not null default now()
);
comment on table public.tag_assignment_history is 'Full history of which tag was assigned to which employee, including replacements.';
create index tag_assignment_history_employee_idx on public.tag_assignment_history (employee_id, assigned_at desc);
create index tag_assignment_history_tag_idx on public.tag_assignment_history (tag_id, assigned_at desc);

create table public.unknown_tag_scans (
  id               uuid primary key,          -- client-generated event ID (idempotent)
  uid              text not null,
  scanned_at       timestamptz not null,
  device_id        text,
  reported_by      uuid,
  acknowledged     boolean not null default false,
  acknowledged_by  uuid,
  acknowledged_at  timestamptz,
  created_at       timestamptz not null default now(),
  updated_at       timestamptz not null default now()
);
comment on table public.unknown_tag_scans is 'Scans of tags that are not registered or not assigned. These never create employees or attendance records.';
create index unknown_tag_scans_open_idx on public.unknown_tag_scans (acknowledged, scanned_at desc);

-- -----------------------------------------------------------------------------
-- Attendance
-- -----------------------------------------------------------------------------
create table public.attendance_sessions (
  id                     uuid primary key default gen_random_uuid(),
  employee_id            uuid not null references public.employees (id),
  status                 public.session_status not null default 'OPEN',
  check_in_at            timestamptz not null,
  check_out_at           timestamptz,
  check_in_event_id      uuid,
  check_out_event_id     uuid,
  check_in_source        public.event_source not null default 'NFC',
  check_out_source       public.event_source,
  incomplete_flagged_at  timestamptz,
  resolved_at            timestamptz,
  resolved_by            uuid,
  created_at             timestamptz not null default now(),
  updated_at             timestamptz not null default now(),
  version                integer not null default 1,
  constraint attendance_sessions_order check (check_out_at is null or check_out_at >= check_in_at),
  constraint attendance_sessions_status_consistency check (
    (status in ('OPEN', 'INCOMPLETE', 'RESOLVED_NO_CHECKOUT') and check_out_at is null)
    or (status in ('COMPLETED', 'CORRECTED') and check_out_at is not null)
  ),
  constraint attendance_sessions_incomplete_flag check (
    status not in ('INCOMPLETE') or incomplete_flagged_at is not null
  )
);
comment on table public.attendance_sessions is 'One row per attendance session (check-in plus optional check-out). Multiple sessions per employee per day are supported.';
comment on column public.attendance_sessions.check_out_at is 'Recorded or administratively corrected check-out time. Never invented automatically.';
-- Never allow two simultaneously open sessions for the same employee.
create unique index attendance_sessions_one_open_per_employee
  on public.attendance_sessions (employee_id) where status = 'OPEN';
create index attendance_sessions_employee_idx on public.attendance_sessions (employee_id, check_in_at desc);
create index attendance_sessions_check_in_idx on public.attendance_sessions (check_in_at);
create index attendance_sessions_updated_at_idx on public.attendance_sessions (updated_at);
create index attendance_sessions_status_idx on public.attendance_sessions (status);

create table public.attendance_events (
  id           uuid primary key,              -- client-generated, globally unique event ID
  employee_id  uuid not null references public.employees (id),
  session_id   uuid not null references public.attendance_sessions (id),
  event_type   public.attendance_event_type not null,
  occurred_at  timestamptz not null,
  source       public.event_source not null,
  tag_uid      text,
  device_id    text,
  device_info  text,
  recorded_by  uuid,
  received_at  timestamptz not null default now(),
  constraint attendance_events_one_type_per_session unique (session_id, event_type)
);
comment on table public.attendance_events is 'Immutable CHECK_IN and CHECK_OUT events. Primary key is the client event ID, which makes synchronisation idempotent.';
create index attendance_events_employee_idx on public.attendance_events (employee_id, occurred_at desc);
create index attendance_events_received_idx on public.attendance_events (received_at);

create table public.scan_submissions (
  id              uuid primary key,           -- same client event ID; idempotency ledger
  request_type    text not null check (request_type in ('NFC_SCAN', 'SELF_CHECK_IN', 'SELF_CHECK_OUT', 'MANUAL_CHECK_IN', 'MANUAL_CHECK_OUT')),
  tag_uid         text,
  employee_id     uuid references public.employees (id),
  occurred_at     timestamptz not null,
  outcome         public.scan_outcome not null,
  message         text not null,
  session_id      uuid references public.attendance_sessions (id),
  reactivated     boolean not null default false,
  device_id       text,
  device_info     text,
  submitted_by    uuid,
  received_at     timestamptz not null default now()
);
comment on table public.scan_submissions is 'Every attendance request received by the server, including ignored and rejected ones. Guarantees that a retried request is processed only once.';
create index scan_submissions_received_idx on public.scan_submissions (received_at desc);
create index scan_submissions_employee_idx on public.scan_submissions (employee_id, occurred_at desc);

create table public.attendance_notes (
  id          uuid primary key default gen_random_uuid(),
  session_id  uuid not null references public.attendance_sessions (id),
  note_type   text not null check (note_type in ('MISSING_CHECKOUT_AUTO', 'ADMIN')),
  body        text not null check (char_length(body) between 1 and 2000),
  created_by  uuid,
  created_at  timestamptz not null default now(),
  updated_at  timestamptz not null default now()
);
comment on table public.attendance_notes is 'Notes attached to an attendance session. Automatic missing check-out notes are permanent and are kept after corrections.';
create unique index attendance_notes_one_auto_note
  on public.attendance_notes (session_id) where note_type = 'MISSING_CHECKOUT_AUTO';
create index attendance_notes_session_idx on public.attendance_notes (session_id);
create index attendance_notes_updated_at_idx on public.attendance_notes (updated_at);

create table public.attendance_corrections (
  id               uuid primary key default gen_random_uuid(),
  session_id       uuid not null references public.attendance_sessions (id),
  correction_type  text not null check (correction_type in ('SET_CHECK_OUT', 'SET_CHECK_IN', 'RESOLVE_NO_CHECKOUT')),
  old_status       public.session_status not null,
  new_status       public.session_status not null,
  old_check_in_at  timestamptz,
  new_check_in_at  timestamptz,
  old_check_out_at timestamptz,
  new_check_out_at timestamptz,
  reason           text not null check (char_length(btrim(reason)) between 3 and 500),
  corrected_by     uuid,
  corrected_by_email text,
  corrected_at     timestamptz not null default now()
);
comment on table public.attendance_corrections is 'Administrative corrections to attendance sessions, with original and updated values.';
create index attendance_corrections_session_idx on public.attendance_corrections (session_id, corrected_at);

-- -----------------------------------------------------------------------------
-- Audit log and settings
-- -----------------------------------------------------------------------------
create table public.audit_logs (
  id           bigint generated always as identity primary key,
  occurred_at  timestamptz not null default now(),
  actor_user_id uuid,
  actor_email  text,
  action       text not null,
  entity_type  text not null,
  entity_id    text,
  summary      text not null,
  details      jsonb not null default '{}'::jsonb
);
comment on table public.audit_logs is 'Append-only audit trail of administrative and automatic actions.';
create index audit_logs_occurred_idx on public.audit_logs (occurred_at desc);
create index audit_logs_entity_idx on public.audit_logs (entity_type, entity_id);
create index audit_logs_action_idx on public.audit_logs (action);

create table public.app_settings (
  key          text primary key,
  value        jsonb not null,
  description  text not null,
  updated_at   timestamptz not null default now(),
  updated_by   uuid
);
comment on table public.app_settings is 'Operational parameters shared by the Android application and the web dashboard.';

insert into public.app_settings (key, value, description) values
  ('min_checkout_interval_minutes', '5'::jsonb,  'Minimum number of minutes between a check-in and a check-out. Earlier scans are ignored.'),
  ('incomplete_session_after_hours', '16'::jsonb, 'An open session is flagged as incomplete when no check-out has been recorded this many hours after the check-in.'),
  ('timezone', '"Europe/Amsterdam"'::jsonb, 'Time zone used for days, reports and displayed times.'),
  ('sync_interval_minutes', '15'::jsonb, 'How often the Android application synchronises in the background (minimum 15).'),
  ('sync_history_days', '35'::jsonb, 'Number of days of attendance history the Android application keeps synchronised locally.'),
  ('feedback_dismiss_seconds', '4'::jsonb, 'How long scan feedback stays on the Android screen.');

-- -----------------------------------------------------------------------------
-- Generic triggers
-- -----------------------------------------------------------------------------
create or replace function public.tg_touch_row()
returns trigger
language plpgsql
set search_path = public
as $$
begin
  new.updated_at := now();
  if tg_op = 'UPDATE' and to_jsonb(new) ? 'version' then
    new := jsonb_populate_record(new, jsonb_build_object('version', coalesce((to_jsonb(old)->>'version')::int, 0) + 1));
  end if;
  return new;
end;
$$;

create trigger employees_touch before update on public.employees for each row execute function public.tg_touch_row();
create trigger user_roles_touch before update on public.user_roles for each row execute function public.tg_touch_row();
create trigger nfc_tags_touch before update on public.nfc_tags for each row execute function public.tg_touch_row();
create trigger tag_history_touch before update on public.tag_assignment_history for each row execute function public.tg_touch_row();
create trigger unknown_tag_scans_touch before update on public.unknown_tag_scans for each row execute function public.tg_touch_row();
create trigger attendance_sessions_touch before update on public.attendance_sessions for each row execute function public.tg_touch_row();
create trigger attendance_notes_touch before update on public.attendance_notes for each row execute function public.tg_touch_row();

-- History must never be deleted.
create or replace function public.tg_prevent_delete()
returns trigger
language plpgsql
set search_path = public
as $$
begin
  raise exception 'Deleting records from % is not allowed. Historical data must be preserved.', tg_table_name
    using errcode = 'P0001';
end;
$$;

create trigger employees_no_delete before delete on public.employees for each row execute function public.tg_prevent_delete();
create trigger attendance_sessions_no_delete before delete on public.attendance_sessions for each row execute function public.tg_prevent_delete();
create trigger attendance_events_no_delete before delete on public.attendance_events for each row execute function public.tg_prevent_delete();
create trigger attendance_notes_no_delete before delete on public.attendance_notes for each row execute function public.tg_prevent_delete();
create trigger attendance_corrections_no_delete before delete on public.attendance_corrections for each row execute function public.tg_prevent_delete();
create trigger audit_logs_no_delete before delete on public.audit_logs for each row execute function public.tg_prevent_delete();
create trigger scan_submissions_no_delete before delete on public.scan_submissions for each row execute function public.tg_prevent_delete();
create trigger tag_history_no_delete before delete on public.tag_assignment_history for each row execute function public.tg_prevent_delete();

-- Attendance events, corrections and audit entries are immutable.
create or replace function public.tg_prevent_update()
returns trigger
language plpgsql
set search_path = public
as $$
begin
  raise exception 'Records in % are immutable.', tg_table_name using errcode = 'P0001';
end;
$$;

create trigger attendance_events_immutable before update on public.attendance_events for each row execute function public.tg_prevent_update();
create trigger attendance_corrections_immutable before update on public.attendance_corrections for each row execute function public.tg_prevent_update();
create trigger audit_logs_immutable before update on public.audit_logs for each row execute function public.tg_prevent_update();
create trigger scan_submissions_immutable before update on public.scan_submissions for each row execute function public.tg_prevent_update();

-- The automatically generated missing check-out note can never be edited.
create or replace function public.tg_protect_auto_note()
returns trigger
language plpgsql
set search_path = public
as $$
begin
  if old.note_type = 'MISSING_CHECKOUT_AUTO'
     and (new.body is distinct from old.body or new.note_type is distinct from old.note_type or new.session_id is distinct from old.session_id) then
    raise exception 'The automatic missing check-out note cannot be modified.' using errcode = 'P0001';
  end if;
  return new;
end;
$$;
create trigger attendance_notes_protect_auto before update on public.attendance_notes for each row execute function public.tg_protect_auto_note();
