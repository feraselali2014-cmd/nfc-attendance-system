// Time helpers. All displayed times use English formatting in the configured
// zone (default Europe/Amsterdam), independent of the browser's own zone.

export const DEFAULT_TZ = 'Europe/Amsterdam';
let currentTz = DEFAULT_TZ;

export function setTimezone(tz: string): void {
  try {
    new Intl.DateTimeFormat('en-GB', { timeZone: tz });
    currentTz = tz;
  } catch {
    currentTz = DEFAULT_TZ;
  }
}
export const getTimezone = (): string => currentTz;

function parts(date: Date, tz = currentTz): Record<string, string> {
  const fmt = new Intl.DateTimeFormat('en-GB', {
    timeZone: tz, year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23',
  });
  const out: Record<string, string> = {};
  for (const p of fmt.formatToParts(date)) out[p.type] = p.value;
  return out;
}

/** HH:mm in the configured zone. */
export function formatTime(iso: string | Date | null | undefined, tz = currentTz): string {
  if (!iso) return '';
  const p = parts(typeof iso === 'string' ? new Date(iso) : iso, tz);
  return `${p.hour}:${p.minute}`;
}

/** e.g. "Tue 10 Mar 2026" */
export function formatDate(iso: string | Date | null | undefined, tz = currentTz): string {
  if (!iso) return '';
  const p: Record<string, string> = {};
  new Intl.DateTimeFormat('en-GB', { timeZone: tz, weekday: 'short', day: 'numeric', month: 'short', year: 'numeric' })
    .formatToParts(typeof iso === 'string' ? new Date(iso) : iso)
    .forEach((x) => { p[x.type] = x.value; });
  return `${p.weekday} ${p.day} ${p.month} ${p.year}`;
}

export function formatDateTime(iso: string | Date | null | undefined, tz = currentTz): string {
  if (!iso) return '';
  return `${formatDate(iso, tz)}, ${formatTime(iso, tz)}`;
}

/** Local calendar date (YYYY-MM-DD) of an instant in the configured zone. */
export function localDate(iso: string | Date, tz = currentTz): string {
  const p = parts(typeof iso === 'string' ? new Date(iso) : iso, tz);
  return `${p.year}-${p.month}-${p.day}`;
}

/** Offset of the zone from UTC in minutes at the given instant. */
function offsetMinutes(date: Date, tz: string): number {
  const p = parts(date, tz);
  const asUtc = Date.UTC(+p.year, +p.month - 1, +p.day, +p.hour, +p.minute, +p.second);
  return Math.round((asUtc - Math.floor(date.getTime() / 1000) * 1000) / 60000);
}

/**
 * Converts a local wall-clock time in the zone to a UTC instant.
 * For times skipped by DST the result moves forward; for repeated times the first occurrence is used.
 */
export function zonedToUtc(dateStr: string, timeStr = '00:00', tz = currentTz): Date {
  const [y, m, d] = dateStr.split('-').map(Number);
  const [hh, mm] = timeStr.split(':').map(Number);
  const guess = Date.UTC(y, m - 1, d, hh, mm);
  const off1 = offsetMinutes(new Date(guess), tz);
  let result = guess - off1 * 60000;
  const off2 = offsetMinutes(new Date(result), tz);
  if (off2 !== off1) result = guess - off2 * 60000;
  return new Date(result);
}

/** [start, end) UTC instants that cover the local dates from..to inclusive. */
export function localRangeToUtc(from: string, to: string, tz = currentTz): { start: string; end: string } {
  return { start: zonedToUtc(from, '00:00', tz).toISOString(), end: zonedToUtc(addDays(to, 1), '00:00', tz).toISOString() };
}

export function addDays(dateStr: string, days: number): string {
  const [y, m, d] = dateStr.split('-').map(Number);
  const dt = new Date(Date.UTC(y, m - 1, d + days));
  return dt.toISOString().slice(0, 10);
}

export function todayLocal(tz = currentTz): string {
  return localDate(new Date(), tz);
}

/** Monday of the ISO week containing the date. */
export function startOfWeek(dateStr: string): string {
  const [y, m, d] = dateStr.split('-').map(Number);
  const dow = new Date(Date.UTC(y, m - 1, d)).getUTCDay(); // 0 = Sunday
  return addDays(dateStr, dow === 0 ? -6 : 1 - dow);
}

export function startOfMonth(dateStr: string): string {
  return `${dateStr.slice(0, 7)}-01`;
}

export function endOfMonth(dateStr: string): string {
  const [y, m] = dateStr.split('-').map(Number);
  return new Date(Date.UTC(y, m, 0)).toISOString().slice(0, 10);
}

export function formatMinutes(min: number | null | undefined): string {
  if (min === null || min === undefined) return '';
  const h = Math.floor(min / 60);
  const m = Math.round(min % 60);
  return `${h}h ${String(m).padStart(2, '0')}m`;
}

/** Value for <input type="datetime-local"> in the configured zone. */
export function toLocalInput(iso: string | Date, tz = currentTz): string {
  const p = parts(typeof iso === 'string' ? new Date(iso) : iso, tz);
  return `${p.year}-${p.month}-${p.day}T${p.hour}:${p.minute}`;
}

export function fromLocalInput(value: string, tz = currentTz): Date {
  const [date, time] = value.split('T');
  return zonedToUtc(date, time, tz);
}
