import { describe, expect, it } from 'vitest';
import { sessionRows, summarize, workedMinutes } from './reports';
import type { Employee, Note, Session } from './types';
import { MISSING_CHECKOUT_NOTE } from './types';

const emp = (id: string, name: string): Employee => ({
  id, employee_code: id.toUpperCase(), full_name: name, status: 'ACTIVE', notes: null,
  status_changed_at: '', created_at: '', updated_at: '',
});
const ses = (id: string, employee: string, status: Session['status'], inAt: string, outAt: string | null): Session => ({
  id, employee_id: employee, status, check_in_at: inAt, check_out_at: outAt, check_in_source: 'NFC', check_out_source: outAt ? 'NFC' : null,
  incomplete_flagged_at: null, resolved_at: null, updated_at: '',
});

const employees = new Map([['e1', emp('e1', 'Bianca Baker')], ['e2', emp('e2', 'Chris Carter')]]);
const sessions: Session[] = [
  ses('s1', 'e1', 'COMPLETED', '2026-03-10T07:00:00Z', '2026-03-10T11:00:00Z'),
  ses('s2', 'e1', 'COMPLETED', '2026-03-10T12:00:00Z', '2026-03-10T16:30:00Z'),
  ses('s3', 'e2', 'INCOMPLETE', '2026-03-10T06:00:00Z', null),
  ses('s4', 'e2', 'CORRECTED', '2026-03-11T06:00:00Z', '2026-03-11T14:30:00Z'),
];
const notes: Note[] = [
  { id: 'n1', session_id: 's3', note_type: 'MISSING_CHECKOUT_AUTO', body: MISSING_CHECKOUT_NOTE, created_at: '' },
  { id: 'n2', session_id: 's4', note_type: 'MISSING_CHECKOUT_AUTO', body: MISSING_CHECKOUT_NOTE, created_at: '' },
];

describe('reports', () => {
  it('19 incomplete sessions have no worked time', () => {
    expect(workedMinutes(sessions[2])).toBeNull();
    expect(workedMinutes(ses('x', 'e1', 'RESOLVED_NO_CHECKOUT', '2026-03-10T06:00:00Z', null))).toBeNull();
  });
  it('06 multiple sessions per day are summed', () => {
    const s = summarize(sessions, employees, notes).find((r) => r.employeeId === 'e1')!;
    expect(s.sessions).toBe(2);
    expect(s.daysPresent).toBe(1);
    expect(s.workedMinutes).toBe(510);
    expect(s.worked).toBe('8h 30m');
  });
  it('20 incomplete sessions appear in the report with the exact note', () => {
    const rows = sessionRows(sessions, employees, notes);
    const incomplete = rows.find((r) => r.status === 'Incomplete')!;
    expect(incomplete.checkOut).toBe('Not recorded');
    expect(incomplete.worked).toBe('');
    expect(incomplete.notes).toBe('Clock-out was not recorded using the NFC system.');
    const s = summarize(sessions, employees, notes).find((r) => r.employeeId === 'e2')!;
    expect(s.incompleteSessions).toBe(1);
    expect(s.workedMinutes).toBe(510);
  });
  it('22 corrected sessions keep the original note and are marked as corrected', () => {
    const row = sessionRows(sessions, employees, notes).find((r) => r.status === 'Corrected')!;
    expect(row.checkOut).toBe('15:30 (corrected)');
    expect(row.notes).toContain(MISSING_CHECKOUT_NOTE);
  });
  it('rows use HH:mm local times', () => {
    const row = sessionRows(sessions, employees, notes)[1];
    expect(row.checkIn).toBe('08:00');
    expect(row.checkOut).toBe('12:00');
  });
});
