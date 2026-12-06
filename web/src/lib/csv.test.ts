import { describe, expect, it } from 'vitest';
import { toCsv } from './csv';

describe('CSV export', () => {
  it('escapes quotes, commas and new lines and adds a BOM', () => {
    const csv = toCsv(['Name', 'Note'], [['Baker, Bianca', 'Said "hello"\nthen left']]);
    expect(csv.startsWith('﻿')).toBe(true);
    expect(csv).toContain('"Baker, Bianca","Said ""hello""\nthen left"');
  });
  it('neutralises spreadsheet formulas', () => {
    expect(toCsv(['A'], [['=SUM(1,2)']])).toContain(`"'=SUM(1,2)"`);
  });
  it('renders empty values for null', () => {
    expect(toCsv(['A', 'B'], [[null, 3]])).toContain('\r\n,3\r\n');
  });
});
