/** RFC 4180 CSV with a UTF-8 BOM so Excel opens it correctly. */
export function toCsv(headers: string[], rows: (string | number | null | undefined)[][]): string {
  const esc = (v: string | number | null | undefined): string => {
    if (v === null || v === undefined) return '';
    let s = String(v);
    // Prevent spreadsheet formula injection.
    if (/^[=+\-@]/.test(s)) s = `'${s}`;
    return /[",\r\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
  };
  return '﻿' + [headers, ...rows].map((r) => r.map(esc).join(',')).join('\r\n') + '\r\n';
}

export function downloadBlob(data: BlobPart, filename: string, type: string): void {
  const url = URL.createObjectURL(new Blob([data], { type }));
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

export interface Sheet {
  name: string;
  headers: string[];
  rows: (string | number | null | undefined)[][];
}

export async function downloadXlsx(sheets: Sheet[], filename: string): Promise<void> {
  const ExcelJS = (await import('exceljs')).default;
  const wb = new ExcelJS.Workbook();
  wb.creator = 'NFC Attendance';
  wb.created = new Date();
  for (const sheet of sheets) {
    const ws = wb.addWorksheet(sheet.name.slice(0, 31));
    ws.addRow(sheet.headers).font = { bold: true };
    sheet.rows.forEach((r) => ws.addRow(r.map((v) => (v === null || v === undefined ? '' : v))));
    ws.columns.forEach((col, i) => {
      const lengths = [sheet.headers[i], ...sheet.rows.map((r) => r[i])].map((v) => String(v ?? '').length);
      col.width = Math.min(60, Math.max(10, ...lengths) + 2);
    });
    ws.views = [{ state: 'frozen', ySplit: 1 }];
  }
  const buffer = await wb.xlsx.writeBuffer();
  downloadBlob(buffer, filename, 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet');
}
