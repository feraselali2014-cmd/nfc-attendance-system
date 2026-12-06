import { useState } from 'react';
import { Badge, ErrorBox, Loading, Modal, PageHeader } from '../components/ui';
import { loadEmployees, loadTags } from '../lib/data';
import { useLoader, useRealtime } from '../lib/hooks';
import { rpc, supabase } from '../lib/supabase';
import { formatDate, formatDateTime } from '../lib/time';
import type { TagHistory, UnknownScan } from '../lib/types';

export default function TagsPage() {
  const { data, error, loading, reload } = useLoader(async () => {
    const [tags, employees, history, unknown] = await Promise.all([
      loadTags(), loadEmployees(),
      supabase.from('tag_assignment_history').select('*').order('assigned_at', { ascending: false }).limit(500),
      supabase.from('unknown_tag_scans').select('*').order('scanned_at', { ascending: false }).limit(500),
    ]);
    if (history.error) throw new Error(history.error.message);
    if (unknown.error) throw new Error(unknown.error.message);
    return { tags, employees, history: history.data as TagHistory[], unknown: unknown.data as UnknownScan[] };
  }, []);
  useRealtime(['nfc_tags', 'unknown_tag_scans'], reload);
  const [registering, setRegistering] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);

  if (loading && !data) return <Loading />;
  if (!data) return <ErrorBox message={error} />;
  const emp = new Map(data.employees.map((e) => [e.id, e]));
  const assigned = data.tags.filter((t) => t.employee_id);
  const unassigned = data.tags.filter((t) => !t.employee_id);
  const openUnknown = data.unknown.filter((u) => !u.acknowledged);

  async function act(fn: () => Promise<unknown>) {
    setActionError(null);
    try { await fn(); reload(); } catch (e) { setActionError((e as Error).message); }
  }

  return (
    <>
      <PageHeader title="NFC Tag Management" subtitle="NTAG215 tags are identified by their UID. A UID is not proof of identity and can be cloned."
        actions={<button className="btn btn-primary" onClick={() => setRegistering(true)}>Register tag</button>} />
      <ErrorBox message={error ?? actionError} />

      <section className="card table-card">
        <h2>Unknown or unassigned tag scans {openUnknown.length > 0 && <Badge tone="red">{openUnknown.length} new</Badge>}</h2>
        <p className="muted small">These scans did not create any attendance record or employee. Assign the tag to an employee on the Employees page, or acknowledge the warning.</p>
        <table><thead><tr><th>Scanned</th><th>Tag UID</th><th>Device</th><th>Status</th><th></th></tr></thead><tbody>
          {data.unknown.slice(0, 100).map((u) => (
            <tr key={u.id}>
              <td>{formatDateTime(u.scanned_at)}</td><td className="mono">{u.uid}</td><td className="small">{u.device_id}</td>
              <td>{u.acknowledged ? <Badge tone="grey">Acknowledged</Badge> : <Badge tone="red">Needs attention</Badge>}</td>
              <td>{!u.acknowledged && <button className="btn btn-small" onClick={() => act(() => rpc('admin_acknowledge_unknown_scan', { p_id: u.id }))}>Acknowledge</button>}</td>
            </tr>
          ))}
          {data.unknown.length === 0 && <tr><td colSpan={5} className="muted">No unknown tag scans.</td></tr>}
        </tbody></table>
      </section>

      <div className="grid-2">
        <section className="card table-card">
          <h2>Assigned tags ({assigned.length})</h2>
          <table><thead><tr><th>Tag UID</th><th>Employee</th><th>Assigned</th></tr></thead><tbody>
            {assigned.map((t) => <tr key={t.id}><td className="mono">{t.uid}</td><td>{emp.get(t.employee_id!)?.full_name}</td><td>{formatDate(t.assigned_at)}</td></tr>)}
          </tbody></table>
        </section>
        <section className="card table-card">
          <h2>Unassigned tags ({unassigned.length})</h2>
          <table><thead><tr><th>Tag UID</th><th>Label</th><th>Status</th><th></th></tr></thead><tbody>
            {unassigned.map((t) => (
              <tr key={t.id}>
                <td className="mono">{t.uid}</td><td>{t.label}</td>
                <td>{t.retired ? <Badge tone="grey">Retired</Badge> : <Badge tone="blue">Available</Badge>}</td>
                <td><button className="btn btn-small" onClick={() => act(() => rpc('admin_set_tag_retired', { p_tag_id: t.id, p_retired: !t.retired }))}>{t.retired ? 'Restore' : 'Retire'}</button></td>
              </tr>
            ))}
          </tbody></table>
        </section>
      </div>

      <section className="card table-card">
        <h2>Employee-tag relationships and replacement history</h2>
        <table><thead><tr><th>Tag UID</th><th>Employee</th><th>Assigned</th><th>Unassigned</th><th>Reason</th></tr></thead><tbody>
          {data.history.map((h) => (
            <tr key={h.id}><td className="mono">{h.tag_uid}</td><td>{emp.get(h.employee_id)?.full_name}</td><td>{formatDateTime(h.assigned_at)}</td>
              <td>{h.unassigned_at ? formatDateTime(h.unassigned_at) : <Badge tone="green">Current</Badge>}</td><td>{h.end_reason}</td></tr>
          ))}
        </tbody></table>
      </section>
      {registering && <RegisterModal onClose={() => setRegistering(false)} onSaved={() => { setRegistering(false); reload(); }} />}
    </>
  );
}

function RegisterModal({ onClose, onSaved }: { onClose: () => void; onSaved: () => void }) {
  const [uid, setUid] = useState('');
  const [label, setLabel] = useState('');
  const [error, setError] = useState<string | null>(null);
  async function save() {
    try { await rpc('admin_register_tag', { p_uid: uid, p_label: label }); onSaved(); } catch (e) { setError((e as Error).message); }
  }
  return (
    <Modal title="Register NFC tag" onClose={onClose} footer={<><button className="btn" onClick={onClose}>Cancel</button><button className="btn btn-primary" disabled={!uid} onClick={save}>Register</button></>}>
      <ErrorBox message={error} />
      <label>Tag UID<input value={uid} onChange={(e) => setUid(e.target.value)} placeholder="04A1B2C3D4E5F6" /></label>
      <label>Label (optional)<input value={label} onChange={(e) => setLabel(e.target.value)} placeholder="Spare tag 12" /></label>
    </Modal>
  );
}
