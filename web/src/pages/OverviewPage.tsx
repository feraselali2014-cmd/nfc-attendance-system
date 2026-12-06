import { useNavigate } from 'react-router-dom';
import { ErrorBox, Loading, PageHeader, SessionStatusBadge, Stat, Badge } from '../components/ui';
import { loadEmployees, loadSessions, runIncompleteDetection } from '../lib/data';
import { useLoader, useRealtime } from '../lib/hooks';
import { supabase } from '../lib/supabase';
import { formatDateTime, formatTime, localRangeToUtc, todayLocal } from '../lib/time';
import type { Session, Submission } from '../lib/types';

const OUTCOME_TONE: Record<string, 'green' | 'blue' | 'amber' | 'red' | 'grey'> = {
  CHECK_IN: 'green', CHECK_OUT: 'blue', IGNORED_TOO_SOON: 'amber', UNKNOWN_TAG: 'red',
  EMPLOYEE_ARCHIVED: 'red', REJECTED_OUT_OF_ORDER: 'red', REJECTED_INVALID: 'red',
};

export default function OverviewPage() {
  const navigate = useNavigate();
  const { data, error, loading, reload } = useLoader(async () => {
    await runIncompleteDetection();
    const today = todayLocal();
    const range = localRangeToUtc(today, today);
    const [employees, todays, open, incomplete, recent, unknown] = await Promise.all([
      loadEmployees(),
      loadSessions(range),
      supabase.from('attendance_sessions').select('*').eq('status', 'OPEN'),
      supabase.from('attendance_sessions').select('id', { count: 'exact', head: true }).eq('status', 'INCOMPLETE'),
      supabase.from('scan_submissions').select('*').order('received_at', { ascending: false }).limit(200),
      supabase.from('unknown_tag_scans').select('id', { count: 'exact', head: true }).eq('acknowledged', false),
    ]);
    for (const r of [open, incomplete, recent, unknown]) if (r.error) throw new Error(r.error.message);
    return { employees, todays: todays.sessions, open: (open.data ?? []) as Session[], incomplete: incomplete.count ?? 0,
      recent: (recent.data ?? []) as Submission[], unknown: unknown.count ?? 0 };
  }, []);
  useRealtime(['attendance_sessions', 'employees', 'unknown_tag_scans'], reload);

  if (loading && !data) return <Loading />;
  if (!data) return <ErrorBox message={error} />;

  const byId = new Map(data.employees.map((e) => [e.id, e]));
  const active = data.employees.filter((e) => e.status === 'ACTIVE');
  const checkedInToday = new Set(data.todays.map((s) => s.employee_id));
  const notCheckedIn = active.filter((e) => !checkedInToday.has(e.id));

  // Synchronisation status per device: latest upload and how long after the scan it arrived.
  const devices = new Map<string, Submission>();
  for (const s of data.recent) if (s.device_id && !devices.has(s.device_id)) devices.set(s.device_id, s);

  return (
    <>
      <PageHeader title="Overview" subtitle={`Today, ${formatDateTime(new Date())}`} actions={<button className="btn" onClick={reload}>Refresh</button>} />
      <ErrorBox message={error} />
      {data.unknown > 0 && (
        <div className="alert alert-warning clickable" onClick={() => navigate('/tags')}>
          {data.unknown} scan(s) of unknown or unassigned NFC tags need attention. Open NFC Tags to review.
        </div>
      )}
      <div className="stats">
        <Stat label="Total employees" value={data.employees.length} onClick={() => navigate('/employees')} />
        <Stat label="Active" value={active.length} tone="green" />
        <Stat label="Temporarily inactive" value={data.employees.filter((e) => e.status === 'TEMPORARILY_INACTIVE').length} tone="amber" />
        <Stat label="Archived" value={data.employees.filter((e) => e.status === 'ARCHIVED').length} tone="grey" />
        <Stat label="Present now" value={data.open.length} tone="green" />
        <Stat label="Not checked in today" value={notCheckedIn.length} tone="grey" />
        <Stat label="Open sessions" value={data.open.length} tone="blue" />
        <Stat label="Incomplete sessions" value={data.incomplete} tone={data.incomplete ? 'amber' : 'grey'} onClick={() => navigate('/attendance?status=INCOMPLETE')} />
      </div>

      <div className="grid-2">
        <section className="card">
          <h2>Currently present</h2>
          {data.open.length === 0 ? <p className="muted">Nobody is checked in.</p> : (
            <table><thead><tr><th>Employee</th><th>Checked in</th><th>Status</th></tr></thead><tbody>
              {[...data.open].sort((a, b) => a.check_in_at.localeCompare(b.check_in_at)).map((s) => (
                <tr key={s.id}><td>{byId.get(s.employee_id)?.full_name}</td><td>{formatDateTime(s.check_in_at)}</td><td><SessionStatusBadge status={s.status} /></td></tr>
              ))}
            </tbody></table>
          )}
        </section>
        <section className="card">
          <h2>Not checked in today ({notCheckedIn.length})</h2>
          {notCheckedIn.length === 0 ? <p className="muted">All active employees have checked in today.</p> : (
            <ul className="plain-list">{notCheckedIn.map((e) => <li key={e.id}>{e.full_name} <span className="muted">({e.employee_code})</span></li>)}</ul>
          )}
        </section>
      </div>

      <section className="card">
        <h2>Synchronisation status</h2>
        {devices.size === 0 ? <p className="muted">No device has uploaded attendance yet.</p> : (
          <table><thead><tr><th>Device</th><th>Last upload received</th><th>Delay after scan</th></tr></thead><tbody>
            {[...devices.values()].map((s) => {
              const delayMin = Math.round((new Date(s.received_at).getTime() - new Date(s.occurred_at).getTime()) / 60000);
              return (
                <tr key={s.device_id}>
                  <td>{s.device_info ?? s.device_id}</td>
                  <td>{formatDateTime(s.received_at)}</td>
                  <td>{delayMin <= 1 ? 'Real time' : `${delayMin} min (uploaded after being offline)`}</td>
                </tr>
              );
            })}
          </tbody></table>
        )}
      </section>

      <section className="card">
        <h2>Recent attendance activity</h2>
        {data.recent.length === 0 ? <p className="muted">No activity yet.</p> : (
          <table><thead><tr><th>Time</th><th>Employee</th><th>Result</th><th>Message</th></tr></thead><tbody>
            {data.recent.slice(0, 20).map((s) => (
              <tr key={s.id}>
                <td>{formatTime(s.occurred_at)} <span className="muted small">{formatDateTime(s.occurred_at).split(',')[0]}</span></td>
                <td>{s.employee_id ? byId.get(s.employee_id)?.full_name : <span className="muted">Unknown tag {s.tag_uid}</span>}</td>
                <td><Badge tone={OUTCOME_TONE[s.outcome] ?? 'grey'}>{s.outcome.replace(/_/g, ' ')}</Badge></td>
                <td className="small">{s.message}</td>
              </tr>
            ))}
          </tbody></table>
        )}
      </section>
    </>
  );
}
