import { describe, expect, it } from 'vitest';
import { addDays, endOfMonth, formatDate, formatMinutes, formatTime, fromLocalInput, localDate, localRangeToUtc, startOfWeek, toLocalInput, zonedToUtc } from './time';

describe('Europe/Amsterdam time handling', () => {
  it('33 formats HH:mm in Amsterdam regardless of browser zone', () => {
    expect(formatTime('2026-07-01T06:15:00Z')).toBe('08:15');
    expect(formatTime('2026-01-15T07:15:00Z')).toBe('08:15');
  });
  it('formats English dates', () => {
    expect(formatDate('2026-03-10T07:00:00Z')).toBe('Tue 10 Mar 2026');
  });
  it('34 converts local time to UTC across DST start', () => {
    expect(zonedToUtc('2026-03-29', '01:30').toISOString()).toBe('2026-03-29T00:30:00.000Z');
    expect(zonedToUtc('2026-03-29', '03:30').toISOString()).toBe('2026-03-29T01:30:00.000Z');
  });
  it('34 converts local time to UTC across DST end', () => {
    expect(zonedToUtc('2026-10-25', '00:00').toISOString()).toBe('2026-10-24T22:00:00.000Z');
    expect(zonedToUtc('2026-10-25', '12:00').toISOString()).toBe('2026-10-25T11:00:00.000Z');
  });
  it('34 day ranges are 23 and 25 hours on DST days', () => {
    const spring = localRangeToUtc('2026-03-29', '2026-03-29');
    expect((new Date(spring.end).getTime() - new Date(spring.start).getTime()) / 3600000).toBe(23);
    const autumn = localRangeToUtc('2026-10-25', '2026-10-25');
    expect((new Date(autumn.end).getTime() - new Date(autumn.start).getTime()) / 3600000).toBe(25);
  });
  it('35 midnight boundary uses the local date', () => {
    expect(localDate('2026-05-10T22:30:00Z')).toBe('2026-05-11');
    expect(localDate('2026-05-10T21:59:59Z')).toBe('2026-05-10');
  });
  it('round-trips datetime-local input values', () => {
    expect(toLocalInput('2026-04-01T14:30:00Z')).toBe('2026-04-01T16:30');
    expect(fromLocalInput('2026-04-01T16:30').toISOString()).toBe('2026-04-01T14:30:00.000Z');
  });
  it('calendar helpers', () => {
    expect(addDays('2026-02-28', 1)).toBe('2026-03-01');
    expect(startOfWeek('2026-03-15')).toBe('2026-03-09'); // Sunday -> Monday
    expect(startOfWeek('2026-03-09')).toBe('2026-03-09');
    expect(endOfMonth('2026-02-10')).toBe('2026-02-28');
    expect(formatMinutes(510)).toBe('8h 30m');
  });
});
