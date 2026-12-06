import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { EmployeeFormModal } from '../components/EmployeeForms';
import { SessionTable } from '../components/SessionTable';
import { EmployeeStatusBadge, ErrorBox, Loading, PageHeader, Stat } from '../components/ui';
import { loadSessions } from '../lib/data';
import { useLoader } from '../lib/hooks';
import { summarize } from '../lib/reports';
import { supabase } from '../lib/supabase';
import { addDays, formatDate, formatDateTime, localRangeToUtc, todayLocal } from '../lib/time';
import type { Employee, NfcTag, TagHistory } from '../lib/types';

export default function EmployeeDetailPage() {
  const { id = '' } = useParams();
  const today = todayLocal();
  const [from, setFrom] = useState(addDays(today, -30));
  const [to, setTo] = useState(today);
  const [editing, setEditing] = useState(false);

  const { data, error, loading, reload } = useLoader(async () => {
    const [emp, tag, history] = await Promise.all([
      supabase.from('employees').select('*').eq('id', id).single(),
      supabase.from('nfc_tags').select('*').eq('employee_id', id).maybeSingle(),
      supabase.from('tag_assignment_history').select('*').eq('employee_id', id).order('assigned_at', { ascending: false }),
    ]);
    if (emp.error) throw new Error(emp.error.message);
    const { sessions, notes } = await loadSessions({ ...localRangeToUtc(from, to), employeeId: id });
    return { employee: emp.data as Employee, tag: tag.data as NfcTag | null, history: (history.data ?? []) as TagHistory[], sessions, notes };
  }, [id, from, to]);

  if (loading && !data) return <Loading />;
  if (!data) return <ErrorBox message={error} />;
  const e = data.employee;
  const map = new Map([[e.id, e]]);
  const summary = summarize(data.sessions, map, data.notes)[0];

  return (
    <>
      <PageHeader title={e.full_name} subtitle={`Employee ID ${e.employee_code}`}
        actions={<><Link className="btn" to="/employees">Back to employees</Link><button className="btn" onClick={() => setEditing(true)}>Edit</button></>} />
      <ErrorBox message={error} />
      <div className="grid-2">
        <section className="card">
          <h2>Details</h2>
          <dl className="details">
            <dt>Status</dt><dd><EmployeeStatusBadge status={e.status} /> <span className="muted small">since {formatDateTime(e.status_changed_at)}</span></dd>
            <dt>NFC tag</dt><dd className="mono">{data.tag?.uid ?? 'None'}</dd>
            <dt>Date added</dt><dd>{formatDateTime(e.created_at)}</dd>
            <dt>Last modified</dt><dd>{formatDateTime(e.updated_at)}</dd>
            <dt>Notes</dt><dd>{e.notes || <span className="muted">None</span>}</dd>
          </dl>
        </section>
        <section className="card">
          <h2>Tag history</h2>
          {data.history.length === 0 ? <p className="muted">No tags have been assigned.</p> : (
            <table><thead><tr><th>Tag</th><th>Assigned</th><th>Unassigned</th><th>Reason</th></tr></thead><tbody>
              {data.history.map((h) => <tr key={h.id}><td className="mono">{h.tag_uid}</td><td>{formatDate(h.assigned_at)}</td><td>{h.unassigned_at ? formatDate(h.unassigned_at) : 'Current'}</td><td>{h.end_reason}</td></tr>)}
            </tbody></table>
          )}
        </section>
      </div>
      <div className="filters">
        <label className="inline">From<input type="date" value={from} onChange={(ev) => setFrom(ev.target.value)} /></label>
        <label className="inline">To<input type="date" value={to} onChange={(ev) => setTo(ev.target.value)} /></label>
      </div>
      <div className="stats">
        <Stat label="Days present" value={summary?.daysPresent ?? 0} />
        <Stat label="Sessions" value={summary?.sessions ?? 0} />
        <Stat label="Worked (completed sessions)" value={summary?.worked ?? '0h 00m'} tone="green" />
        <Stat label="Incomplete sessions" value={summary?.incompleteSessions ?? 0} tone="amber" />
      </div>
      <div className="card table-card">
        <h2>Attendance history</h2>
        <SessionTable sessions={data.sessions} notes={data.notes} employees={map} onChanged={reload} showEmployee={false} />
      </div>
      {editing && <EmployeeFormModal employee={e} onClose={() => setEditing(false)} onSaved={() => { setEditing(false); reload(); }} />}
    </>
  );
}
