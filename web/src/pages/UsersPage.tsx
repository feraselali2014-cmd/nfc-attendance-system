import { useState } from 'react';
import { Badge, ErrorBox, Loading, PageHeader } from '../components/ui';
import { loadEmployees } from '../lib/data';
import { useAuth } from '../lib/auth';
import { useLoader } from '../lib/hooks';
import { rpc } from '../lib/supabase';
import { formatDate } from '../lib/time';

interface AppUser { user_id: string; email: string; role: 'ADMIN' | 'DEVICE'; employee_id: string | null; employee_name: string | null; created_at: string }

export default function UsersPage() {
  const { me } = useAuth();
  const { data, error, loading, reload } = useLoader(async () => {
    const [users, employees] = await Promise.all([rpc<AppUser[]>('admin_list_users'), loadEmployees()]);
    return { users, employees };
  }, []);
  const [email, setEmail] = useState('');
  const [role, setRole] = useState<'ADMIN' | 'DEVICE'>('DEVICE');
  const [employeeCode, setEmployeeCode] = useState('');
  const [actionError, setActionError] = useState<string | null>(null);

  async function grant() {
    setActionError(null);
    try {
      await rpc('grant_app_role', { p_email: email, p_role: role, p_employee_code: employeeCode || null });
      setEmail(''); setEmployeeCode('');
      reload();
    } catch (e) { setActionError((e as Error).message); }
  }
  async function revoke(id: string) {
    if (!window.confirm('Remove this user\'s access to the attendance system?')) return;
    try { await rpc('revoke_app_role', { p_user_id: id }); reload(); } catch (e) { setActionError((e as Error).message); }
  }

  if (loading && !data) return <Loading />;
  return (
    <>
      <PageHeader title="Users and Roles" subtitle="ADMIN: dashboard and full management. DEVICE: attendance terminal account for the Android phone." />
      <ErrorBox message={error ?? actionError} />
      <section className="card">
        <h2>Grant access</h2>
        <p className="muted small">First create the user in the Supabase Dashboard (Authentication &gt; Users &gt; Add user). Then grant a role here.
          Link an administrator to their own employee record so they can use "Register My Check-In" on the Android app.</p>
        <div className="filters">
          <input type="email" placeholder="user@company.com" value={email} onChange={(e) => setEmail(e.target.value)} />
          <select value={role} onChange={(e) => setRole(e.target.value as 'ADMIN')}><option value="DEVICE">DEVICE</option><option value="ADMIN">ADMIN</option></select>
          <select value={employeeCode} onChange={(e) => setEmployeeCode(e.target.value)}>
            <option value="">No linked employee</option>
            {(data?.employees ?? []).map((e) => <option key={e.id} value={e.employee_code}>{e.full_name} ({e.employee_code})</option>)}
          </select>
          <button className="btn btn-primary" disabled={!email} onClick={grant}>Grant role</button>
        </div>
      </section>
      <section className="card table-card">
        <table><thead><tr><th>Email</th><th>Role</th><th>Linked employee</th><th>Since</th><th></th></tr></thead><tbody>
          {data?.users.map((u) => (
            <tr key={u.user_id}>
              <td>{u.email}</td><td><Badge tone={u.role === 'ADMIN' ? 'purple' : 'blue'}>{u.role}</Badge></td>
              <td>{u.employee_name ?? <span className="muted">None</span>}</td><td>{formatDate(u.created_at)}</td>
              <td>{u.user_id !== me?.user_id && <button className="btn btn-small btn-danger" onClick={() => revoke(u.user_id)}>Remove access</button>}</td>
            </tr>
          ))}
        </tbody></table>
      </section>
    </>
  );
}
