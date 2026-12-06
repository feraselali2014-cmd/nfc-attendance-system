import { NavLink, Navigate, Route, Routes } from 'react-router-dom';
import { useAuth } from './lib/auth';
import { isConfigured } from './lib/supabase';
import LoginPage from './pages/LoginPage';
import OverviewPage from './pages/OverviewPage';
import EmployeesPage from './pages/EmployeesPage';
import EmployeeDetailPage from './pages/EmployeeDetailPage';
import AttendancePage from './pages/AttendancePage';
import ReportsPage from './pages/ReportsPage';
import TagsPage from './pages/TagsPage';
import SettingsPage from './pages/SettingsPage';
import AuditPage from './pages/AuditPage';
import UsersPage from './pages/UsersPage';
import { getTimezone } from './lib/time';

const NAV = [
  ['/', 'Overview'],
  ['/employees', 'Employees'],
  ['/attendance', 'Attendance'],
  ['/reports', 'Reports'],
  ['/tags', 'NFC Tags'],
  ['/settings', 'Settings'],
  ['/audit', 'Audit Log'],
  ['/users', 'Users'],
] as const;

export default function App() {
  const { session, me, loading, signOut } = useAuth();

  if (!isConfigured) {
    return (
      <div className="center-page">
        <div className="card narrow">
          <h1>Configuration required</h1>
          <p>The dashboard is not connected to a Supabase project. Set <code>VITE_SUPABASE_URL</code> and <code>VITE_SUPABASE_ANON_KEY</code> (see <code>web/.env.example</code>) and rebuild.</p>
        </div>
      </div>
    );
  }
  if (loading) return <div className="center-page muted">Loading...</div>;
  if (!session) return <LoginPage />;
  if (!me) return <div className="center-page muted">Loading your account...</div>;
  if (me.role !== 'ADMIN') {
    return (
      <div className="center-page">
        <div className="card narrow">
          <h1>Access denied</h1>
          <p>The account <strong>{me.email}</strong> does not have administrator permission for the dashboard.</p>
          <button className="btn" onClick={() => void signOut()}>Sign out</button>
        </div>
      </div>
    );
  }

  return (
    <div className="layout">
      <aside className="sidebar">
        <div className="brand">NFC Attendance</div>
        <nav>
          {NAV.map(([to, label]) => (
            <NavLink key={to} to={to} end={to === '/'} className={({ isActive }) => (isActive ? 'active' : '')}>{label}</NavLink>
          ))}
        </nav>
        <div className="sidebar-footer">
          <div className="muted small">{me.email}</div>
          <div className="muted small">Time zone: {getTimezone()}</div>
          <button className="btn btn-small" onClick={() => void signOut()}>Sign out</button>
        </div>
      </aside>
      <main className="content">
        <Routes>
          <Route path="/" element={<OverviewPage />} />
          <Route path="/employees" element={<EmployeesPage />} />
          <Route path="/employees/:id" element={<EmployeeDetailPage />} />
          <Route path="/attendance" element={<AttendancePage />} />
          <Route path="/reports" element={<ReportsPage />} />
          <Route path="/tags" element={<TagsPage />} />
          <Route path="/settings" element={<SettingsPage />} />
          <Route path="/audit" element={<AuditPage />} />
          <Route path="/users" element={<UsersPage />} />
          <Route path="*" element={<Navigate to="/" replace />} />
        </Routes>
      </main>
    </div>
  );
}
