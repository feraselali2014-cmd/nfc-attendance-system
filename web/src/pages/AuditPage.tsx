import { useState } from 'react';
import { ErrorBox, Loading, PageHeader } from '../components/ui';
import { useLoader } from '../lib/hooks';
import { supabase } from '../lib/supabase';
import { addDays, formatDateTime, localRangeToUtc, todayLocal } from '../lib/time';
import type { AuditLog } from '../lib/types';
import { downloadBlob, toCsv } from '../lib/csv';

const PAGE = 100;

export default function AuditPage() {
  const today = todayLocal();
  const [from, setFrom] = useState(addDays(today, -30));
  const [to, setTo] = useState(today);
  const [action, setAction] = useState('');
  const [search, setSearch] = useState('');
  const [page, setPage] = useState(0);

  const { data, error, loading } = useLoader(async () => {
    const r = localRangeToUtc(from, to);
    let q = supabase.from('audit_logs').select('*', { count: 'exact' }).gte('occurred_at', r.start).lt('occurred_at', r.end);
    if (action) q = q.eq('action', action);
    if (search.trim()) q = q.ilike('summary', `%${search.trim()}%`);
    const res = await q.order('occurred_at', { ascending: false }).range(page * PAGE, page * PAGE + PAGE - 1);
    if (res.error) throw new Error(res.error.message);
    return { rows: res.data as AuditLog[], count: res.count ?? 0 };
  }, [from, to, action, search, page]);

  const actions = ['EMPLOYEE_CREATED', 'EMPLOYEE_UPDATED', 'EMPLOYEE_ACTIVATED', 'EMPLOYEE_DEACTIVATED', 'EMPLOYEE_ARCHIVED', 'EMPLOYEE_AUTO_REACTIVATED',
    'TAG_REGISTERED', 'TAG_ASSIGNED', 'TAG_REPLACED', 'TAG_UNASSIGNED', 'TAG_RETIRED', 'ATTENDANCE_CORRECTED', 'ATTENDANCE_RESOLVED_NO_CHECKOUT',
    'ATTENDANCE_NOTE_ADDED', 'SESSION_FLAGGED_INCOMPLETE', 'MANUAL_CHECK_IN', 'MANUAL_CHECK_OUT', 'ADMIN_SELF_CHECK_IN', 'ADMIN_SELF_CHECK_OUT',
    'SETTING_CHANGED', 'ROLE_GRANTED', 'ROLE_REVOKED', 'ARCHIVED_EMPLOYEE_SCAN'];

  return (
    <>
      <PageHeader title="Audit Log" subtitle="Append-only record of administrative and automatic actions. Entries cannot be edited or deleted." />
      <ErrorBox message={error} />
      <div className="filters">
        <label className="inline">From<input type="date" value={from} onChange={(e) => { setFrom(e.target.value); setPage(0); }} /></label>
        <label className="inline">To<input type="date" value={to} onChange={(e) => { setTo(e.target.value); setPage(0); }} /></label>
        <select value={action} onChange={(e) => { setAction(e.target.value); setPage(0); }}>
          <option value="">All actions</option>
          {actions.map((a) => <option key={a} value={a}>{a.replace(/_/g, ' ').toLowerCase()}</option>)}
        </select>
        <input placeholder="Search text" value={search} onChange={(e) => { setSearch(e.target.value); setPage(0); }} />
        <button className="btn" disabled={!data} onClick={() => data && downloadBlob(toCsv(['Time', 'User', 'Action', 'Entity', 'Summary', 'Details'],
          data.rows.map((r) => [formatDateTime(r.occurred_at), r.actor_email, r.action, `${r.entity_type} ${r.entity_id ?? ''}`, r.summary, JSON.stringify(r.details)])),
          `audit-log-${from}_${to}.csv`, 'text/csv;charset=utf-8')}>Export page as CSV</button>
      </div>
      <div className="card table-card">
        {loading && !data ? <Loading /> : (
          <table><thead><tr><th>Time</th><th>User</th><th>Action</th><th>Summary</th></tr></thead><tbody>
            {data?.rows.map((r) => (
              <tr key={r.id}>
                <td className="nowrap">{formatDateTime(r.occurred_at)}</td>
                <td>{r.actor_email}</td>
                <td className="small">{r.action.replace(/_/g, ' ').toLowerCase()}</td>
                <td><div>{r.summary}</div>{Object.keys(r.details ?? {}).length > 0 && <details><summary className="small muted">Details</summary><pre>{JSON.stringify(r.details, null, 2)}</pre></details>}</td>
              </tr>
            ))}
            {data?.rows.length === 0 && <tr><td colSpan={4} className="muted">No audit entries in this period.</td></tr>}
          </tbody></table>
        )}
        {data && data.count > PAGE && (
          <div className="pager">
            <button className="btn btn-small" disabled={page === 0} onClick={() => setPage(page - 1)}>Previous</button>
            <span>Page {page + 1} of {Math.ceil(data.count / PAGE)}</span>
            <button className="btn btn-small" disabled={(page + 1) * PAGE >= data.count} onClick={() => setPage(page + 1)}>Next</button>
          </div>
        )}
      </div>
    </>
  );
}
