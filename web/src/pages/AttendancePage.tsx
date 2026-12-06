import { useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { SessionTable } from '../components/SessionTable';
import { ErrorBox, Loading, Modal, PageHeader } from '../components/ui';
import { loadEmployees, loadSessions, runIncompleteDetection } from '../lib/data';
import { useLoader, useRealtime } from '../lib/hooks';
import { rpc } from '../lib/supabase';
import { addDays, fromLocalInput, localRangeToUtc, toLocalInput, todayLocal } from '../lib/time';
import type { Employee } from '../lib/types';

export default function AttendancePage() {
  const [params, setParams] = useSearchParams();
  const today = todayLocal();
  const [from, setFrom] = useState(params.get('from') ?? addDays(today, -6));
  const [to, setTo] = useState(params.get('to') ?? today);
  const [employeeId, setEmployeeId] = useState(params.get('employee') ?? '');
  const status = params.get('status') ?? '';
  const [manual, setManual] = useState(false);

  const { data, error, loading, reload } = useLoader(async () => {
    await runIncompleteDetection();
    const employees = await loadEmployees();
    // Incomplete sessions are shown regardless of the date range so none are missed.
    const range = status === 'INCOMPLETE' ? { start: '1970-01-01T00:00:00Z', end: '2999-01-01T00:00:00Z' } : localRangeToUtc(from, to);
    const { sessions, notes } = await loadSessions({ ...range, employeeId: employeeId || undefined, statuses: status ? [status] : undefined });
    return { employees, sessions, notes };
  }, [from, to, employeeId, status]);
  useRealtime(['attendance_sessions'], reload);

  const employees = new Map((data?.employees ?? []).map((e) => [e.id, e]));
  const setStatus = (s: string) => { const p = new URLSearchParams(params); if (s) p.set('status', s); else p.delete('status'); setParams(p); };

  return (
    <>
      <PageHeader title="Attendance Management" subtitle="Sessions, incomplete check-outs, corrections and notes."
        actions={<button className="btn" onClick={() => setManual(true)}>Manual check-in / check-out</button>} />
      <ErrorBox message={error} />
      <div className="tabs">
        {[['', 'All sessions'], ['INCOMPLETE', 'Incomplete (needs review)'], ['OPEN', 'Open'], ['CORRECTED', 'Corrected']].map(([v, l]) => (
          <button key={v} className={status === v ? 'tab active' : 'tab'} onClick={() => setStatus(v)}>{l}</button>
        ))}
      </div>
      <div className="filters">
        {status !== 'INCOMPLETE' && <>
          <label className="inline">From<input type="date" value={from} onChange={(e) => setFrom(e.target.value)} /></label>
          <label className="inline">To<input type="date" value={to} onChange={(e) => setTo(e.target.value)} /></label>
          <button className="btn btn-small" onClick={() => { setFrom(today); setTo(today); }}>Today</button>
        </>}
        <select value={employeeId} onChange={(e) => setEmployeeId(e.target.value)}>
          <option value="">All employees</option>
          {(data?.employees ?? []).map((e) => <option key={e.id} value={e.id}>{e.full_name} ({e.employee_code})</option>)}
        </select>
      </div>
      {status === 'INCOMPLETE' && (
        <div className="alert alert-warning">
          These sessions have a check-in but no recorded check-out. No check-out time has been invented.
          Enter the confirmed check-out time, or resolve the session without a check-out. Every action is recorded in the audit log.
        </div>
      )}
      <div className="card table-card">
        {loading && !data ? <Loading /> : <SessionTable sessions={data?.sessions ?? []} notes={data?.notes ?? []} employees={employees} onChanged={reload} />}
      </div>
      {manual && data && <ManualModal employees={data.employees.filter((e) => e.status !== 'ARCHIVED')} onClose={() => setManual(false)} onSaved={() => { setManual(false); reload(); }} />}
    </>
  );
}

function ManualModal({ employees, onClose, onSaved }: { employees: Employee[]; onClose: () => void; onSaved: () => void }) {
  const [employeeId, setEmployeeId] = useState('');
  const [action, setAction] = useState<'CHECK_IN' | 'CHECK_OUT'>('CHECK_IN');
  const [at, setAt] = useState(toLocalInput(new Date()));
  const [reason, setReason] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [result, setResult] = useState<string | null>(null);
  async function save() {
    setError(null);
    try {
      const r = await rpc<{ outcome: string; message: string }>('admin_manual_attendance', {
        p_event_id: crypto.randomUUID(), p_employee_id: employeeId, p_action: action, p_occurred_at: fromLocalInput(at).toISOString(), p_reason: reason,
      });
      if (r.outcome === 'CHECK_IN' || r.outcome === 'CHECK_OUT') onSaved(); else setResult(r.message);
    } catch (e) { setError((e as Error).message); }
  }
  return (
    <Modal title="Manual attendance" onClose={onClose}
      footer={<><button className="btn" onClick={onClose}>Close</button><button className="btn btn-primary" disabled={!employeeId || reason.trim().length < 3} onClick={save}>Register</button></>}>
      <ErrorBox message={error} />
      {result && <div className="alert alert-warning">{result}</div>}
      <label>Employee<select value={employeeId} onChange={(e) => setEmployeeId(e.target.value)}>
        <option value="">Select...</option>
        {employees.map((e) => <option key={e.id} value={e.id}>{e.full_name} ({e.employee_code})</option>)}
      </select></label>
      <label>Action<select value={action} onChange={(e) => setAction(e.target.value as 'CHECK_IN')}>
        <option value="CHECK_IN">Check-in</option><option value="CHECK_OUT">Check-out</option>
      </select></label>
      <label>Time<input type="datetime-local" value={at} onChange={(e) => setAt(e.target.value)} /></label>
      <label>Reason (required)<input value={reason} onChange={(e) => setReason(e.target.value)} placeholder="Employee forgot the NFC tag" /></label>
      <p className="muted small">The same rules as NFC scans apply (no double check-in, minimum interval, no check-out without an open session).</p>
    </Modal>
  );
}
