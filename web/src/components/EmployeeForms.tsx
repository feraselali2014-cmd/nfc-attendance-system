import { useState } from 'react';
import { ErrorBox, Modal } from './ui';
import { rpc } from '../lib/supabase';
import type { Employee, EmployeeStatus, NfcTag } from '../lib/types';
import { EMPLOYEE_STATUS_LABEL } from '../lib/types';

export function EmployeeFormModal({ employee, onClose, onSaved }: { employee: Employee | null; onClose: () => void; onSaved: () => void }) {
  const [code, setCode] = useState(employee?.employee_code ?? '');
  const [name, setName] = useState(employee?.full_name ?? '');
  const [notes, setNotes] = useState(employee?.notes ?? '');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function save() {
    setBusy(true); setError(null);
    try {
      await rpc('admin_save_employee', { p_id: employee?.id ?? null, p_employee_code: code, p_full_name: name, p_notes: notes });
      onSaved();
    } catch (e) { setError((e as Error).message); } finally { setBusy(false); }
  }

  return (
    <Modal title={employee ? 'Edit employee' : 'Add employee'} onClose={onClose}
      footer={<><button className="btn" onClick={onClose}>Cancel</button><button className="btn btn-primary" disabled={busy || !code || !name} onClick={save}>Save</button></>}>
      <ErrorBox message={error} />
      <label>Employee ID<input value={code} onChange={(e) => setCode(e.target.value)} placeholder="EMP-001" maxLength={32} /></label>
      <label>Full name<input value={name} onChange={(e) => setName(e.target.value)} maxLength={120} /></label>
      <label>Administrative notes<textarea value={notes} onChange={(e) => setNotes(e.target.value)} rows={4} maxLength={2000} /></label>
    </Modal>
  );
}

export function StatusModal({ employee, target, onClose, onSaved }: { employee: Employee; target: EmployeeStatus; onClose: () => void; onSaved: () => void }) {
  const [reason, setReason] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  async function save() {
    setBusy(true); setError(null);
    try {
      await rpc('admin_set_employee_status', { p_id: employee.id, p_status: target, p_reason: reason });
      onSaved();
    } catch (e) { setError((e as Error).message); } finally { setBusy(false); }
  }
  return (
    <Modal title={`Change status to ${EMPLOYEE_STATUS_LABEL[target]}`} onClose={onClose}
      footer={<><button className="btn" onClick={onClose}>Cancel</button><button className="btn btn-primary" disabled={busy} onClick={save}>Confirm</button></>}>
      <ErrorBox message={error} />
      <p>{employee.full_name} ({employee.employee_code}) will be set to <strong>{EMPLOYEE_STATUS_LABEL[target]}</strong>. Attendance history is always preserved.</p>
      {target === 'TEMPORARILY_INACTIVE' && <p className="muted">If the employee scans their assigned tag later, they are reactivated automatically.</p>}
      {target === 'ARCHIVED' && <p className="muted">Scans by archived employees are rejected and no attendance is recorded.</p>}
      <label>Reason (optional)<input value={reason} onChange={(e) => setReason(e.target.value)} maxLength={500} /></label>
    </Modal>
  );
}

export function TagModal({ employee, currentTag, unassignedTags, onClose, onSaved }: {
  employee: Employee; currentTag: NfcTag | undefined; unassignedTags: NfcTag[]; onClose: () => void; onSaved: () => void;
}) {
  const [uid, setUid] = useState('');
  const [reason, setReason] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  async function assign() {
    setBusy(true); setError(null);
    try {
      await rpc('admin_assign_tag', { p_employee_id: employee.id, p_uid: uid, p_reason: reason });
      onSaved();
    } catch (e) { setError((e as Error).message); } finally { setBusy(false); }
  }
  async function unassign() {
    if (!window.confirm(`Unassign tag ${currentTag?.uid} from ${employee.full_name}?`)) return;
    setBusy(true); setError(null);
    try {
      await rpc('admin_unassign_tag', { p_employee_id: employee.id, p_reason: reason });
      onSaved();
    } catch (e) { setError((e as Error).message); } finally { setBusy(false); }
  }
  return (
    <Modal title={`NFC tag for ${employee.full_name}`} onClose={onClose}
      footer={<>
        {currentTag && <button className="btn btn-danger" disabled={busy} onClick={unassign}>Unassign current tag</button>}
        <button className="btn" onClick={onClose}>Cancel</button>
        <button className="btn btn-primary" disabled={busy || !uid} onClick={assign}>{currentTag ? 'Replace tag' : 'Assign tag'}</button>
      </>}>
      <ErrorBox message={error} />
      <p>Current tag: <strong>{currentTag ? currentTag.uid : 'none'}</strong></p>
      <label>New tag UID (hexadecimal, for example 04A1B2C3D4E5F6)
        <input value={uid} onChange={(e) => setUid(e.target.value)} placeholder="04:A1:B2:C3:D4:E5:F6" />
      </label>
      {unassignedTags.length > 0 && (
        <label>Or choose a registered unassigned tag
          <select value="" onChange={(e) => setUid(e.target.value)}>
            <option value="">Select...</option>
            {unassignedTags.map((t) => <option key={t.id} value={t.uid}>{t.uid}{t.label ? ` - ${t.label}` : ''}</option>)}
          </select>
        </label>
      )}
      <label>Reason (optional)<input value={reason} onChange={(e) => setReason(e.target.value)} placeholder="Lost tag" /></label>
      <p className="muted small">Tip: the easiest way to read a tag UID is to scan the tag on the Android app (Employee Management &gt; Assign tag), or scan it once in attendance mode and copy the UID from the unknown-tag list on the NFC Tags page.</p>
    </Modal>
  );
}
