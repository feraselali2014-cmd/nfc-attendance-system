import { useMemo, useState } from 'react';
import { ErrorBox, Loading, PageHeader, SessionStatusBadge } from '../components/ui';
import { downloadBlob, downloadXlsx, toCsv } from '../lib/csv';
import { loadEmployees, loadSessions } from '../lib/data';
import { useLoader } from '../lib/hooks';
import { sessionRows, summarize } from '../lib/reports';
import { addDays, endOfMonth, formatDateTime, localRangeToUtc, startOfMonth, startOfWeek, todayLocal } from '../lib/time';
import type { SessionStatus } from '../lib/types';

type Kind = 'daily' | 'weekly' | 'monthly' | 'employee' | 'incomplete';

const KIND_LABEL: Record<Kind, string> = {
  daily: 'Daily report', weekly: 'Weekly report', monthly: 'Monthly report', employee: 'Employee report', incomplete: 'Incomplete sessions report',
};

export default function ReportsPage() {
  const today = todayLocal();
  const [kind, setKind] = useState<Kind>('daily');
  const [anchor, setAnchor] = useState(today);
  const [from, setFrom] = useState(addDays(today, -30));
  const [to, setTo] = useState(today);
  const [employeeId, setEmployeeId] = useState('');
  const [exportError, setExportError] = useState<string | null>(null);

  const period = useMemo(() => {
    switch (kind) {
      case 'daily': return { from: anchor, to: anchor };
      case 'weekly': { const s = startOfWeek(anchor); return { from: s, to: addDays(s, 6) }; }
      case 'monthly': return { from: startOfMonth(anchor), to: endOfMonth(anchor) };
      default: return { from, to };
    }
  }, [kind, anchor, from, to]);

  const { data, error, loading } = useLoader(async () => {
    const employees = await loadEmployees();
    const { sessions, notes } = await loadSessions({
      ...localRangeToUtc(period.from, period.to),
      employeeId: kind === 'employee' && employeeId ? employeeId : undefined,
      statuses: kind === 'incomplete' ? ['INCOMPLETE', 'RESOLVED_NO_CHECKOUT', 'CORRECTED'] : undefined,
    });
    // The incomplete report lists every session that had a missing check-out (also after correction).
    const filtered = kind === 'incomplete'
      ? sessions.filter((s) => s.status !== 'CORRECTED' || notes.some((n) => n.session_id === s.id && n.note_type === 'MISSING_CHECKOUT_AUTO'))
      : sessions;
    return { employees, sessions: filtered, notes };
  }, [period.from, period.to, kind, employeeId]);

  const employees = useMemo(() => new Map((data?.employees ?? []).map((e) => [e.id, e])), [data]);
  const rows = useMemo(() => (data ? sessionRows(data.sessions, employees, data.notes) : []), [data, employees]);
  const summary = useMemo(() => (data ? summarize(data.sessions, employees, data.notes) : []), [data, employees]);

  const title = `${KIND_LABEL[kind]} ${period.from === period.to ? period.from : `${period.from} to ${period.to}`}`;
  const fileBase = `attendance-${kind}-${period.from}_${period.to}`;
  const summaryHeaders = ['Employee ID', 'Employee', 'Days present', 'Sessions', 'Completed sessions', 'Incomplete sessions', 'Open sessions', 'Worked minutes', 'Worked'];
  const summaryRows = summary.map((s) => [s.employeeCode, s.employeeName, s.daysPresent, s.sessions, s.completedSessions, s.incompleteSessions, s.openSessions, s.workedMinutes, s.worked]);
  const detailHeaders = ['Date', 'Employee ID', 'Employee', 'Check-in', 'Check-out', 'Status', 'Worked minutes', 'Worked', 'Notes'];
  const detailRows = rows.map((r) => [r.date, r.employeeCode, r.employeeName, r.checkIn, r.checkOut, r.status, r.workedMinutes, r.worked, r.notes]);
  const footnote = [`Generated ${formatDateTime(new Date())} (Europe/Amsterdam). Worked time only counts sessions with a recorded or corrected check-out.`];

  async function exportXlsx() {
    setExportError(null);
    try {
      await downloadXlsx([
        { name: 'Summary', headers: summaryHeaders, rows: [...summaryRows, [], [footnote[0]]] },
        { name: 'Sessions', headers: detailHeaders, rows: detailRows },
      ], `${fileBase}.xlsx`);
    } catch (e) { setExportError((e as Error).message); }
  }

  return (
    <>
      <PageHeader title="Reports" subtitle="Daily, weekly, monthly, employee and incomplete-session reports with CSV and XLSX export." />
      <ErrorBox message={error ?? exportError} />
      <div className="tabs">
        {(Object.keys(KIND_LABEL) as Kind[]).map((k) => <button key={k} className={kind === k ? 'tab active' : 'tab'} onClick={() => setKind(k)}>{KIND_LABEL[k].replace(' report', '')}</button>)}
      </div>
      <div className="filters">
        {(kind === 'daily' || kind === 'weekly' || kind === 'monthly') && (
          <label className="inline">{kind === 'daily' ? 'Day' : kind === 'weekly' ? 'Any day in the week' : 'Any day in the month'}
            <input type="date" value={anchor} onChange={(e) => setAnchor(e.target.value)} /></label>
        )}
        {(kind === 'employee' || kind === 'incomplete') && <>
          <label className="inline">From<input type="date" value={from} onChange={(e) => setFrom(e.target.value)} /></label>
          <label className="inline">To<input type="date" value={to} onChange={(e) => setTo(e.target.value)} /></label>
        </>}
        {kind === 'employee' && (
          <select value={employeeId} onChange={(e) => setEmployeeId(e.target.value)}>
            <option value="">All employees</option>
            {(data?.employees ?? []).map((e) => <option key={e.id} value={e.id}>{e.full_name} ({e.employee_code})</option>)}
          </select>
        )}
        <button className="btn" disabled={!data} onClick={() => downloadBlob(toCsv(detailHeaders, detailRows), `${fileBase}-sessions.csv`, 'text/csv;charset=utf-8')}>Export sessions CSV</button>
        <button className="btn" disabled={!data} onClick={() => downloadBlob(toCsv(summaryHeaders, summaryRows), `${fileBase}-summary.csv`, 'text/csv;charset=utf-8')}>Export summary CSV</button>
        <button className="btn btn-primary" disabled={!data} onClick={() => void exportXlsx()}>Export XLSX</button>
      </div>
      <h2>{title}</h2>
      {loading && !data ? <Loading /> : (
        <>
          <section className="card table-card">
            <h3>Attendance summary</h3>
            <table><thead><tr>{summaryHeaders.filter((h) => h !== 'Worked minutes').map((h) => <th key={h}>{h}</th>)}</tr></thead><tbody>
              {summary.map((s) => <tr key={s.employeeId}><td>{s.employeeCode}</td><td>{s.employeeName}</td><td>{s.daysPresent}</td><td>{s.sessions}</td><td>{s.completedSessions}</td>
                <td className={s.incompleteSessions ? 'text-warning' : ''}>{s.incompleteSessions}</td><td>{s.openSessions}</td><td>{s.worked}</td></tr>)}
              {summary.length === 0 && <tr><td colSpan={8} className="muted">No attendance in this period.</td></tr>}
            </tbody></table>
            <p className="muted small">{footnote[0]}</p>
          </section>
          <section className="card table-card">
            <h3>Sessions</h3>
            <table><thead><tr><th>Date</th><th>Employee</th><th>Check-in</th><th>Check-out</th><th>Status</th><th>Worked</th><th>Notes</th></tr></thead><tbody>
              {data?.sessions.slice().sort((a, b) => a.check_in_at.localeCompare(b.check_in_at)).map((s, i) => {
                const r = rows[i];
                return <tr key={s.id}><td>{r.date}</td><td>{r.employeeName}</td><td>{r.checkIn}</td><td>{r.checkOut}</td><td><SessionStatusBadge status={s.status as SessionStatus} /></td><td>{r.worked}</td><td className="small">{r.notes}</td></tr>;
              })}
            </tbody></table>
          </section>
        </>
      )}
    </>
  );
}
