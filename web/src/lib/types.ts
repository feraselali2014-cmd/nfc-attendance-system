export type EmployeeStatus = 'ACTIVE' | 'TEMPORARILY_INACTIVE' | 'ARCHIVED';
export type SessionStatus = 'OPEN' | 'COMPLETED' | 'INCOMPLETE' | 'CORRECTED' | 'RESOLVED_NO_CHECKOUT';

export interface Employee {
  id: string;
  employee_code: string;
  full_name: string;
  status: EmployeeStatus;
  notes: string | null;
  status_changed_at: string;
  created_at: string;
  updated_at: string;
}

export interface NfcTag {
  id: string;
  uid: string;
  label: string | null;
  employee_id: string | null;
  assigned_at: string | null;
  retired: boolean;
  created_at: string;
  updated_at: string;
}

export interface TagHistory {
  id: string;
  tag_id: string;
  tag_uid: string;
  employee_id: string;
  assigned_at: string;
  unassigned_at: string | null;
  end_reason: string | null;
}

export interface UnknownScan {
  id: string;
  uid: string;
  scanned_at: string;
  device_id: string | null;
  acknowledged: boolean;
}

export interface Session {
  id: string;
  employee_id: string;
  status: SessionStatus;
  check_in_at: string;
  check_out_at: string | null;
  check_in_source: string;
  check_out_source: string | null;
  incomplete_flagged_at: string | null;
  resolved_at: string | null;
  updated_at: string;
}

export interface Note {
  id: string;
  session_id: string;
  note_type: 'MISSING_CHECKOUT_AUTO' | 'ADMIN';
  body: string;
  created_at: string;
}

export interface Correction {
  id: string;
  session_id: string;
  correction_type: string;
  old_status: SessionStatus;
  new_status: SessionStatus;
  old_check_in_at: string | null;
  new_check_in_at: string | null;
  old_check_out_at: string | null;
  new_check_out_at: string | null;
  reason: string;
  corrected_by_email: string | null;
  corrected_at: string;
}

export interface AuditLog {
  id: number;
  occurred_at: string;
  actor_email: string | null;
  action: string;
  entity_type: string;
  entity_id: string | null;
  summary: string;
  details: Record<string, unknown>;
}

export interface Setting {
  key: string;
  value: unknown;
  description: string;
  updated_at: string;
}

export interface Submission {
  id: string;
  request_type: string;
  tag_uid: string | null;
  employee_id: string | null;
  occurred_at: string;
  outcome: string;
  message: string;
  device_id: string | null;
  device_info: string | null;
  received_at: string;
}

export const EMPLOYEE_STATUS_LABEL: Record<EmployeeStatus, string> = {
  ACTIVE: 'Active',
  TEMPORARILY_INACTIVE: 'Temporarily Inactive',
  ARCHIVED: 'Archived',
};

export const SESSION_STATUS_LABEL: Record<SessionStatus, string> = {
  OPEN: 'Open',
  COMPLETED: 'Completed',
  INCOMPLETE: 'Incomplete',
  CORRECTED: 'Corrected',
  RESOLVED_NO_CHECKOUT: 'Resolved without check-out',
};

export const MISSING_CHECKOUT_NOTE = 'Clock-out was not recorded using the NFC system.';
