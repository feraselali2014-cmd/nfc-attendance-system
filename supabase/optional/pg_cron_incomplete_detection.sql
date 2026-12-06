-- Optional: scheduled detection of incomplete attendance sessions.
-- Requires the pg_cron extension (Supabase Dashboard > Database > Extensions > pg_cron).
-- Without it, detection still runs every time the dashboard loads and every time
-- the Android application synchronises.
create extension if not exists pg_cron with schema extensions;

select cron.schedule(
  'detect-incomplete-attendance-sessions',
  '*/15 * * * *',
  $$select public.detect_incomplete_sessions();$$
);
