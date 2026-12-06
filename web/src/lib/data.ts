import { fetchAll, supabase } from './supabase';
import type { Correction, Employee, NfcTag, Note, Session } from './types';

export async function loadEmployees(): Promise<Employee[]> {
  return fetchAll<Employee>((from, to) => supabase.from('employees').select('*').order('full_name').range(from, to));
}

export async function loadEmployeeMap(): Promise<Map<string, Employee>> {
  return new Map((await loadEmployees()).map((e) => [e.id, e]));
}

export async function loadTags(): Promise<NfcTag[]> {
  return fetchAll<NfcTag>((from, to) => supabase.from('nfc_tags').select('*').order('uid').range(from, to));
}

export interface SessionFilter {
  start: string;
  end: string;
  employeeId?: string;
  statuses?: string[];
}

/** Sessions whose check-in lies in [start, end) plus their notes. */
export async function loadSessions(f: SessionFilter): Promise<{ sessions: Session[]; notes: Note[] }> {
  const sessions = await fetchAll<Session>((from, to) => {
    let q = supabase.from('attendance_sessions').select('*').gte('check_in_at', f.start).lt('check_in_at', f.end);
    if (f.employeeId) q = q.eq('employee_id', f.employeeId);
    if (f.statuses?.length) q = q.in('status', f.statuses);
    return q.order('check_in_at', { ascending: false }).range(from, to);
  });
  const notes = await loadNotes(sessions.map((s) => s.id));
  return { sessions, notes };
}

export async function loadNotes(sessionIds: string[]): Promise<Note[]> {
  const out: Note[] = [];
  for (let i = 0; i < sessionIds.length; i += 200) {
    const chunk = sessionIds.slice(i, i + 200);
    const { data, error } = await supabase.from('attendance_notes').select('*').in('session_id', chunk).order('created_at');
    if (error) throw new Error(error.message);
    out.push(...(data as Note[]));
  }
  return out;
}

export async function loadCorrections(sessionId: string): Promise<Correction[]> {
  const { data, error } = await supabase.from('attendance_corrections').select('*').eq('session_id', sessionId).order('corrected_at');
  if (error) throw new Error(error.message);
  return data as Correction[];
}

export async function runIncompleteDetection(): Promise<void> {
  await supabase.rpc('detect_incomplete_sessions', {});
}
