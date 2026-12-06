import { useState } from 'react';
import { ErrorBox, Loading, PageHeader } from '../components/ui';
import { useLoader } from '../lib/hooks';
import { rpc, supabase } from '../lib/supabase';
import { formatDateTime, setTimezone } from '../lib/time';
import type { Setting } from '../lib/types';

const LABELS: Record<string, { label: string; unit?: string; group: string }> = {
  min_checkout_interval_minutes: { label: 'Minimum interval between check-in and check-out', unit: 'minutes', group: 'Attendance rules' },
  incomplete_session_after_hours: { label: 'Flag a session as incomplete when no check-out is recorded after', unit: 'hours', group: 'Incomplete-session detection' },
  timezone: { label: 'Time zone', group: 'General' },
  sync_interval_minutes: { label: 'Background synchronisation interval of the Android app', unit: 'minutes (minimum 15)', group: 'Synchronisation' },
  sync_history_days: { label: 'Days of attendance history kept on the Android device', unit: 'days', group: 'Synchronisation' },
  feedback_dismiss_seconds: { label: 'Scan feedback display time on the Android app', unit: 'seconds', group: 'Android application' },
};

export default function SettingsPage() {
  const { data, error, loading, reload } = useLoader(async () => {
    const { data, error } = await supabase.from('app_settings').select('*').order('key');
    if (error) throw new Error(error.message);
    return data as Setting[];
  }, []);
  if (loading && !data) return <Loading />;
  return (
    <>
      <PageHeader title="System Settings" subtitle="Changes apply to the dashboard immediately and to the Android app after its next synchronisation. Every change is audited." />
      <ErrorBox message={error} />
      <div className="settings">
        {(data ?? []).map((s) => <SettingRow key={s.key} setting={s} onSaved={reload} />)}
      </div>
      <section className="card">
        <h2>How incomplete sessions are detected</h2>
        <p>An open session (check-in without check-out) is flagged as <strong>Incomplete</strong> once the configured number of hours has passed since the check-in.
          Before that, the employee may still be working, so the session stays open. Detection runs when the dashboard loads, when the Android app synchronises,
          when the employee scans again, and (optionally) every 15 minutes via the pg_cron job described in the Supabase setup guide.</p>
        <p>The flagged session keeps its original check-in, receives the note "Clock-out was not recorded using the NFC system.", and is never given an invented check-out time.</p>
      </section>
    </>
  );
}

function SettingRow({ setting, onSaved }: { setting: Setting; onSaved: () => void }) {
  const meta = LABELS[setting.key] ?? { label: setting.key, group: 'Other' };
  const [value, setValue] = useState(String(setting.value));
  const [error, setError] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);
  const isText = setting.key === 'timezone';
  async function save() {
    setError(null); setSaved(false);
    try {
      const v = isText ? value.trim() : Number(value);
      await rpc('admin_update_setting', { p_key: setting.key, p_value: v });
      if (isText) setTimezone(String(v));
      setSaved(true);
      onSaved();
    } catch (e) { setError((e as Error).message); }
  }
  return (
    <div className="card setting">
      <div className="muted small">{meta.group}</div>
      <label>{meta.label}
        <div className="inline-input">
          <input type={isText ? 'text' : 'number'} value={value} onChange={(e) => setValue(e.target.value)} />
          {meta.unit && <span className="muted">{meta.unit}</span>}
          <button className="btn btn-primary btn-small" onClick={save} disabled={value === String(setting.value)}>Save</button>
        </div>
      </label>
      <div className="muted small">{setting.description} Last changed {formatDateTime(setting.updated_at)}.</div>
      {saved && <div className="text-success small">Saved.</div>}
      <ErrorBox message={error} />
    </div>
  );
}
