import { useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { EmployeeFormModal, StatusModal, TagModal } from '../components/EmployeeForms';
import { EmployeeStatusBadge, ErrorBox, Loading, PageHeader } from '../components/ui';
import { loadEmployees, loadTags } from '../lib/data';
import { useLoader, useRealtime } from '../lib/hooks';
import { formatDate } from '../lib/time';
import type { Employee, EmployeeStatus } from '../lib/types';

export default function EmployeesPage() {
  const { data, error, loading, reload } = useLoader(async () => {
    const [employees, tags] = await Promise.all([loadEmployees(), loadTags()]);
    return { employees, tags };
  }, []);
  useRealtime(['employees', 'nfc_tags'], reload);
  const [query, setQuery] = useState('');
  const [status, setStatus] = useState<'' | EmployeeStatus>('');
  const [editing, setEditing] = useState<Employee | null | undefined>(undefined);
  const [statusChange, setStatusChange] = useState<{ e: Employee; s: EmployeeStatus } | null>(null);
  const [tagFor, setTagFor] = useState<Employee | null>(null);

  const tagByEmployee = useMemo(() => new Map((data?.tags ?? []).filter((t) => t.employee_id).map((t) => [t.employee_id!, t])), [data]);
  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase();
    return (data?.employees ?? []).filter((e) =>
      (!status || e.status === status) &&
      (!q || e.full_name.toLowerCase().includes(q) || e.employee_code.toLowerCase().includes(q) || (tagByEmployee.get(e.id)?.uid.toLowerCase().includes(q) ?? false)));
  }, [data, query, status, tagByEmployee]);

  if (loading && !data) return <Loading />;
  const done = () => { setEditing(undefined); setStatusChange(null); setTagFor(null); reload(); };

  return (
    <>
      <PageHeader title="Employee Management" subtitle={`${data?.employees.length ?? 0} employees. Records are never deleted; archive instead.`}
        actions={<button className="btn btn-primary" onClick={() => setEditing(null)}>Add employee</button>} />
      <ErrorBox message={error} />
      <div className="filters">
        <input placeholder="Search by name, Employee ID or tag UID" value={query} onChange={(e) => setQuery(e.target.value)} />
        <select value={status} onChange={(e) => setStatus(e.target.value as EmployeeStatus | '')}>
          <option value="">All statuses</option>
          <option value="ACTIVE">Active</option>
          <option value="TEMPORARILY_INACTIVE">Temporarily Inactive</option>
          <option value="ARCHIVED">Archived</option>
        </select>
      </div>
      <div className="card table-card">
        <table>
          <thead><tr><th>Employee ID</th><th>Name</th><th>Status</th><th>NFC tag</th><th>Added</th><th>Last modified</th><th>Actions</th></tr></thead>
          <tbody>
            {filtered.map((e) => (
              <tr key={e.id}>
                <td>{e.employee_code}</td>
                <td><Link to={`/employees/${e.id}`}>{e.full_name}</Link></td>
                <td><EmployeeStatusBadge status={e.status} /></td>
                <td className="mono">{tagByEmployee.get(e.id)?.uid ?? <span className="muted">None</span>}</td>
                <td>{formatDate(e.created_at)}</td>
                <td>{formatDate(e.updated_at)}</td>
                <td className="row-actions">
                  <button className="btn btn-small" onClick={() => setEditing(e)}>Edit</button>
                  <button className="btn btn-small" onClick={() => setTagFor(e)} disabled={e.status === 'ARCHIVED'}>Tag</button>
                  {e.status !== 'ACTIVE' && <button className="btn btn-small" onClick={() => setStatusChange({ e, s: 'ACTIVE' })}>Activate</button>}
                  {e.status === 'ACTIVE' && <button className="btn btn-small" onClick={() => setStatusChange({ e, s: 'TEMPORARILY_INACTIVE' })}>Deactivate</button>}
                  {e.status !== 'ARCHIVED' && <button className="btn btn-small" onClick={() => setStatusChange({ e, s: 'ARCHIVED' })}>Archive</button>}
                </td>
              </tr>
            ))}
            {filtered.length === 0 && <tr><td colSpan={7} className="muted">No employees match the filter.</td></tr>}
          </tbody>
        </table>
      </div>
      {editing !== undefined && <EmployeeFormModal employee={editing} onClose={() => setEditing(undefined)} onSaved={done} />}
      {statusChange && <StatusModal employee={statusChange.e} target={statusChange.s} onClose={() => setStatusChange(null)} onSaved={done} />}
      {tagFor && <TagModal employee={tagFor} currentTag={tagByEmployee.get(tagFor.id)} unassignedTags={(data?.tags ?? []).filter((t) => !t.employee_id && !t.retired)}
        onClose={() => setTagFor(null)} onSaved={done} />}
    </>
  );
}
