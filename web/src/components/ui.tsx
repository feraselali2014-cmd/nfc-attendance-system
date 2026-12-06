import { useEffect, type ReactNode } from 'react';
import type { EmployeeStatus, SessionStatus } from '../lib/types';
import { EMPLOYEE_STATUS_LABEL, SESSION_STATUS_LABEL } from '../lib/types';

export function Badge({ tone, children }: { tone: 'green' | 'blue' | 'amber' | 'red' | 'grey' | 'purple'; children: ReactNode }) {
  return <span className={`badge badge-${tone}`}>{children}</span>;
}

export function EmployeeStatusBadge({ status }: { status: EmployeeStatus }) {
  const tone = status === 'ACTIVE' ? 'green' : status === 'TEMPORARILY_INACTIVE' ? 'amber' : 'grey';
  return <Badge tone={tone}>{EMPLOYEE_STATUS_LABEL[status]}</Badge>;
}

export function SessionStatusBadge({ status }: { status: SessionStatus }) {
  const tone = { OPEN: 'green', COMPLETED: 'blue', INCOMPLETE: 'amber', CORRECTED: 'purple', RESOLVED_NO_CHECKOUT: 'grey' }[status] as 'green';
  return <Badge tone={tone}>{SESSION_STATUS_LABEL[status]}</Badge>;
}

export function ErrorBox({ message }: { message: string | null | undefined }) {
  if (!message) return null;
  return <div className="alert alert-error" role="alert">{message}</div>;
}

export function Loading() {
  return <div className="muted">Loading...</div>;
}

export function Modal({ title, onClose, children, footer }: { title: string; onClose: () => void; children: ReactNode; footer?: ReactNode }) {
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => { if (e.key === 'Escape') onClose(); };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onClose]);
  return (
    <div className="modal-backdrop" onMouseDown={onClose}>
      <div className="modal" role="dialog" aria-modal="true" aria-label={title} onMouseDown={(e) => e.stopPropagation()}>
        <div className="modal-header"><h2>{title}</h2><button className="btn-icon" onClick={onClose} aria-label="Close">×</button></div>
        <div className="modal-body">{children}</div>
        {footer && <div className="modal-footer">{footer}</div>}
      </div>
    </div>
  );
}

export function Stat({ label, value, tone = 'blue', onClick }: { label: string; value: ReactNode; tone?: string; onClick?: () => void }) {
  return (
    <div className={`stat stat-${tone} ${onClick ? 'clickable' : ''}`} onClick={onClick}>
      <div className="stat-value">{value}</div>
      <div className="stat-label">{label}</div>
    </div>
  );
}

export function PageHeader({ title, subtitle, actions }: { title: string; subtitle?: string; actions?: ReactNode }) {
  return (
    <div className="page-header">
      <div><h1>{title}</h1>{subtitle && <p className="muted">{subtitle}</p>}</div>
      {actions && <div className="actions">{actions}</div>}
    </div>
  );
}
