import { useState } from 'react';
import { ErrorBox, Modal, SessionStatusBadge } from './ui';
import { loadCorrections } from '../lib/data';
import { useLoader } from '../lib/hooks';
import { workedMinutes } from '../lib/reports';
import { rpc } from '../lib/supabase';
import { formatDate, formatDateTime, formatMinutes, formatTime, fromLocalInput, toLocalInput } from '../lib/time';
import type { Employee, Note, Session } from '../lib/types';
import { SESSION_STATUS_LABEL } from '../lib/types';

export function SessionTable({ sessions, notes, employees, onChanged, showEmployee = true }: {
  sessions: Session[]; notes: Note[]; employees: Map<string, Employee>; onChanged: () => void; showEmployee?: boolean;
}) {
  const [correcting, setCorrecting] = useState<Session | null>(null);
  const [resolving, setResolving] = useState<Session | null>(null);
  const [noting, setNoting] = useState<Session | null>(null);
  const [history, setHistory] = useState<Session | null>(null);
  const done = () => { setCorrecting(null); setResolving(null); setNoting(null); onChanged(); };

  return (
    <>
      <table>
        <thead><tr><th>Date</th>{showEmployee && <th>Employee</th>}<th>Check-in</th><th>Check-out</th><th>Worked</th><th>Status</th><th>Notes</th><th>Actions</th></tr></thead>
        <tbody>
          {sessions.map((s) => {
            const e = employees.get(s.employee_id);
            const sessionNotes = notes.filter((n) => n.session_id === s.id);
            return (
              <tr key={s.id} className={s.status === 'INCOMPLETE' ? 'row-warning' : ''}>
                <td>{formatDate(s.check_in_at)}</td>
                {showEmployee && <td>{e ? `${e.full_name} (${e.employee_code})` : s.employee_id}</td>}
                <td>{formatTime(s.check_in_at)}{s.check_in_source !== 'NFC' && <span className="muted small"> ({s.check_in_source === 'ADMIN_SELF' ? 'button' : 'manual'})</span>}</td>
                <td>
                  {s.check_out_at ? formatTime(s.check_out_at) : s.status === 'OPEN' ? <span className="muted">Open</span> : <span className="text-warning">Not recorded</span>}
                  {s.status === 'CORRECTED' && <span className="muted small"> (corrected)</span>}
                </td>
                <td>{formatMinutes(workedMinutes(s)) || <span className="muted">-</span>}</td>
                <td><SessionStatusBadge status={s.status} /></td>
                <td className="small">{sessionNotes.map((n) => <div key={n.id} className={n.note_type === 'MISSING_CHECKOUT_AUTO' ? 'note-auto' : ''}>{n.body}</div>)}</td>
                <td className="row-actions">
                  {s.status !== 'RESOLVED_NO_CHECKOUT' && <button className="btn btn-small" onClick={() => setCorrecting(s)}>{s.status === 'INCOMPLETE' || s.status === 'OPEN' ? 'Enter check-out' : 'Correct'}</button>}
                  {s.status === 'INCOMPLETE' && <button className="btn btn-small" onClick={() => setResolving(s)}>Resolve without check-out</button>}
                  <button className="btn btn-small" onClick={() => setNoting(s)}>Add note</button>
                  <button className="btn btn-small" onClick={() => setHistory(s)}>History</button>
                </td>
              </tr>
            );
          })}
          {sessions.length === 0 && <tr><td colSpan={8} className="muted">No attendance sessions found.</td></tr>}
        </tbody>
      </table>
      {correcting && <CorrectModal session={correcting} onClose={() => setCorrecting(null)} onSaved={done} />}
      {resolving && <ResolveModal session={resolving} onClose={() => setResolving(null)} onSaved={done} />}
      {noting && <NoteModal session={noting} onClose={() => setNoting(null)} onSaved={done} />}
      {history && <HistoryModal session={history} notes={notes.filter((n) => n.session_id === history.id)} onClose={() => setHistory(null)} />}
    </>
  );
}

function CorrectModal({ session, onClose, onSaved }: { session: Session; onClose: () => void; onSaved: () => void }) {
  const [checkIn, setCheckIn] = useState(toLocalInput(session.check_in_at));
  const [checkOut, setCheckOut] = useState(session.check_out_at ? toLocalInput(session.check_out_at) : toLocalInput(session.check_in_at));
  const [reason, setReason] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  async function save() {
    setBusy(true); setError(null);
    try {
      const newIn = fromLocalInput(checkIn).toISOString();
      await rpc('admin_correct_session', {
        p_session_id: session.id,
        p_check_out_at: fromLocalInput(checkOut).toISOString(),
        p_reason: reason,
        p_check_in_at: newIn !== new Date(session.check_in_at).toISOString() ? newIn : null,
      });
      onSaved();
    } catch (e) { setError((e as Error).message); } finally { setBusy(false); }
  }
  return (
    <Modal title="Correct attendance session" onClose={onClose}
      footer={<><button className="btn" onClick={onClose}>Cancel</button><button className="btn btn-primary" disabled={busy || reason.trim().length < 3} onClick={save}>Save correction</button></>}>
      <ErrorBox message={error} />
      <p>Original check-in: <strong>{formatDateTime(session.check_in_at)}</strong>. Status: {SESSION_STATUS_LABEL[session.status]}.</p>
      <label>Check-in<input type="datetime-local" value={checkIn} onChange={(e) => setCheckIn(e.target.value)} /></label>
      <label>Check-out<input type="datetime-local" value={checkOut} onChange={(e) => setCheckOut(e.target.value)} /></label>
      <label>Reason (required)<input value={reason} onChange={(e) => setReason(e.target.value)} placeholder="Employee confirmed leaving at 17:00" /></label>
      <p className="muted small">The correction, your account, the time of the correction and the original and new values are stored in the correction history and the audit log. Automatic notes stay attached to the session.</p>
    </Modal>
  );
}

function ResolveModal({ session, onClose, onSaved }: { session: Session; onClose: () => void; onSaved: () => void }) {
  const [reason, setReason] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  async function save() {
    setBusy(true); setError(null);
    try { await rpc('admin_resolve_without_checkout', { p_session_id: session.id, p_reason: reason }); onSaved(); }
    catch (e) { setError((e as Error).message); } finally { setBusy(false); }
  }
  return (
    <Modal title="Resolve without check-out" onClose={onClose}
      footer={<><button className="btn" onClick={onClose}>Cancel</button><button className="btn btn-primary" disabled={busy || reason.trim().length < 3} onClick={save}>Resolve</button></>}>
      <ErrorBox message={error} />
      <p>The session is marked as reviewed. No check-out time is recorded and no working time is counted.</p>
      <label>Reason (required)<input value={reason} onChange={(e) => setReason(e.target.value)} /></label>
    </Modal>
  );
}

function NoteModal({ session, onClose, onSaved }: { session: Session; onClose: () => void; onSaved: () => void }) {
  const [body, setBody] = useState('');
  const [error, setError] = useState<string | null>(null);
  async function save() {
    try { await rpc('admin_add_session_note', { p_session_id: session.id, p_body: body }); onSaved(); }
    catch (e) { setError((e as Error).message); }
  }
  return (
    <Modal title="Add note" onClose={onClose}
      footer={<><button className="btn" onClick={onClose}>Cancel</button><button className="btn btn-primary" disabled={!body.trim()} onClick={save}>Add note</button></>}>
      <ErrorBox message={error} />
      <label>Note<textarea rows={4} value={body} onChange={(e) => setBody(e.target.value)} maxLength={2000} /></label>
    </Modal>
  );
}

function HistoryModal({ session, notes, onClose }: { session: Session; notes: Note[]; onClose: () => void }) {
  const { data, error } = useLoader(() => loadCorrections(session.id), [session.id]);
  return (
    <Modal title="Session history" onClose={onClose}>
      <ErrorBox message={error} />
      <p>Checked in {formatDateTime(session.check_in_at)} ({session.check_in_source}).</p>
      {session.incomplete_flagged_at && <p>Flagged as incomplete on {formatDateTime(session.incomplete_flagged_at)}.</p>}
      <h3>Notes</h3>
      {notes.length === 0 ? <p className="muted">No notes.</p> : <ul>{notes.map((n) => <li key={n.id}>{formatDateTime(n.created_at)}: {n.body}{n.note_type === 'MISSING_CHECKOUT_AUTO' && ' (automatic)'}</li>)}</ul>}
      <h3>Corrections</h3>
      {!data || data.length === 0 ? <p className="muted">No corrections.</p> : (
        <table><thead><tr><th>When</th><th>By</th><th>Change</th><th>Reason</th></tr></thead><tbody>
          {data.map((c) => (
            <tr key={c.id}>
              <td>{formatDateTime(c.corrected_at)}</td>
              <td>{c.corrected_by_email}</td>
              <td className="small">
                Status: {SESSION_STATUS_LABEL[c.old_status]} → {SESSION_STATUS_LABEL[c.new_status]}<br />
                {c.old_check_in_at !== c.new_check_in_at && <>Check-in: {formatDateTime(c.old_check_in_at)} → {formatDateTime(c.new_check_in_at)}<br /></>}
                Check-out: {c.old_check_out_at ? formatDateTime(c.old_check_out_at) : 'not recorded'} → {c.new_check_out_at ? formatDateTime(c.new_check_out_at) : 'not recorded'}
              </td>
              <td>{c.reason}</td>
            </tr>
          ))}
        </tbody></table>
      )}
    </Modal>
  );
}
