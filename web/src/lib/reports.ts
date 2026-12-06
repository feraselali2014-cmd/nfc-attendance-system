import type { Employee, Note, Session } from './types';
import { MISSING_CHECKOUT_NOTE, SESSION_STATUS_LABEL } from './types';
import { formatMinutes, formatTime, localDate } from './time';

/** Worked minutes are only counted for sessions with a recorded or corrected check-out. */
export function workedMinutes(s: Pick<Session, 'status' | 'check_in_at' | 'check_out_at'>): number | null {
  if ((s.status === 'COMPLETED' || s.status === 'CORRECTED') && s.check_out_at) {
    return Math.round((new Date(s.check_out_at).getTime() - new Date(s.check_in_at).getTime()) / 60000);
  }
  return null;
}

export function hadMissingCheckout(s: Session, notes: Note[]): boolean {
  return s.status === 'INCOMPLETE' || s.status === 'RESOLVED_NO_CHECKOUT' ||
    notes.some((n) => n.session_id === s.id && n.note_type === 'MISSING_CHECKOUT_AUTO');
}

export interface SessionRow {
  date: string;
  employeeCode: string;
  employeeName: string;
  checkIn: string;
  checkOut: string;
  status: string;
  workedMinutes: number | null;
  worked: string;
  notes: string;
}

export function sessionRows(sessions: Session[], employees: Map<string, Employee>, notes: Note[]): SessionRow[] {
  return [...sessions]
    .sort((a, b) => a.check_in_at.localeCompare(b.check_in_at))
    .map((s) => {
      const e = employees.get(s.employee_id);
      const mins = workedMinutes(s);
      const sessionNotes = notes.filter((n) => n.session_id === s.id).map((n) => n.body);
      let checkOut = s.check_out_at ? formatTime(s.check_out_at) : 'Not recorded';
      if (s.status === 'CORRECTED' && s.check_out_at) checkOut += ' (corrected)';
      if (s.status === 'OPEN') checkOut = 'Open';
      return {
        date: localDate(s.check_in_at),
        employeeCode: e?.employee_code ?? '',
        employeeName: e?.full_name ?? 'Unknown employee',
        checkIn: formatTime(s.check_in_at),
        checkOut,
        status: SESSION_STATUS_LABEL[s.status],
        workedMinutes: mins,
        worked: formatMinutes(mins),
        notes: sessionNotes.join(' | '),
      };
    });
}

export interface EmployeeSummary {
  employeeId: string;
  employeeCode: string;
  employeeName: string;
  daysPresent: number;
  sessions: number;
  completedSessions: number;
  incompleteSessions: number;
  openSessions: number;
  workedMinutes: number;
  worked: string;
}

export function summarize(sessions: Session[], employees: Map<string, Employee>, notes: Note[]): EmployeeSummary[] {
  const by = new Map<string, Session[]>();
  for (const s of sessions) {
    const list = by.get(s.employee_id) ?? [];
    list.push(s);
    by.set(s.employee_id, list);
  }
  const result: EmployeeSummary[] = [];
  for (const [employeeId, list] of by) {
    const e = employees.get(employeeId);
    const total = list.reduce((sum, s) => sum + (workedMinutes(s) ?? 0), 0);
    result.push({
      employeeId,
      employeeCode: e?.employee_code ?? '',
      employeeName: e?.full_name ?? 'Unknown employee',
      daysPresent: new Set(list.map((s) => localDate(s.check_in_at))).size,
      sessions: list.length,
      completedSessions: list.filter((s) => workedMinutes(s) !== null).length,
      incompleteSessions: list.filter((s) => hadMissingCheckout(s, notes) && s.status !== 'CORRECTED').length,
      openSessions: list.filter((s) => s.status === 'OPEN').length,
      workedMinutes: total,
      worked: formatMinutes(total),
    });
  }
  return result.sort((a, b) => a.employeeName.localeCompare(b.employeeName));
}

export { MISSING_CHECKOUT_NOTE };
