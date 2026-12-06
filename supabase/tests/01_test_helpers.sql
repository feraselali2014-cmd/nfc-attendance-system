-- Test helpers (local test database only).
create schema if not exists tests;
grant usage on schema tests to authenticated, anon;

create or replace function tests.ok(p_condition boolean, p_name text) returns void language plpgsql as $$
begin
  if p_condition is true then
    raise notice 'PASS: %', p_name;
  else
    raise exception 'FAIL: %', p_name;
  end if;
end $$;

-- Asserts that a SQL statement raises an error whose message contains p_expected.
create or replace function tests.throws(p_sql text, p_expected text, p_name text) returns void language plpgsql as $$
begin
  begin
    execute p_sql;
  exception when others then
    if position(lower(p_expected) in lower(sqlerrm)) > 0 then
      raise notice 'PASS: %', p_name;
      return;
    end if;
    raise exception 'FAIL: % (unexpected error: %)', p_name, sqlerrm;
  end;
  raise exception 'FAIL: % (no error raised)', p_name;
end $$;

create or replace function tests.login(p_user uuid) returns void language plpgsql as $$
begin
  perform set_config('request.jwt.claims', json_build_object('sub', p_user, 'role', 'authenticated')::text, false);
end $$;

-- Amsterdam local time helper: tests.ams('2026-03-10 08:00')
create or replace function tests.ams(p_local text) returns timestamptz language sql immutable as $$
  select (p_local::timestamp at time zone 'Europe/Amsterdam')
$$;

grant execute on all functions in schema tests to authenticated, anon;

-- Fixture: one administrator (linked to employee ADMIN-1), one device account,
-- one user without role, and three employees with tags.
create or replace function tests.seed() returns void language plpgsql as $$
begin
  insert into auth.users (id, email) values
    ('00000000-0000-0000-0000-00000000000a', 'admin@example.com'),
    ('00000000-0000-0000-0000-00000000000d', 'device@example.com'),
    ('00000000-0000-0000-0000-00000000000e', 'norole@example.com');
  insert into public.employees (id, employee_code, full_name) values
    ('10000000-0000-0000-0000-000000000001', 'ADMIN-1', 'Alex Admin'),
    ('10000000-0000-0000-0000-000000000002', 'EMP-002', 'Bianca Baker'),
    ('10000000-0000-0000-0000-000000000003', 'EMP-003', 'Chris Carter');
  insert into public.user_roles (user_id, role, employee_id) values
    ('00000000-0000-0000-0000-00000000000a', 'ADMIN', '10000000-0000-0000-0000-000000000001'),
    ('00000000-0000-0000-0000-00000000000d', 'DEVICE', null);
  insert into public.nfc_tags (uid, employee_id, assigned_at) values
    ('04A1B2C3D4E5F6', '10000000-0000-0000-0000-000000000002', now()),
    ('04112233445566', '10000000-0000-0000-0000-000000000003', now());
end $$;
