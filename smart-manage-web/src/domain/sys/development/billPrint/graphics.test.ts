import { describe, expect, it } from 'vitest';
import { logoUrl, verifyGraphics } from './graphics';
import type { PrintTemplate } from './api';

const png =
  'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/aZkAAAAASUVORK5CYII=';
const template = {
  purpose: 'BILL',
  head: ['supplier'],
  barcodeField: '$number',
  qrField: 'supplier',
  logoPng: png,
} as PrintTemplate;

describe('打印模板图形', () => {
  it('模板只接受内嵌 PNG，阻止外部地址和超限文件', () => {
    expect(logoUrl(png)).toBe('data:image/png;base64,' + png);
    for (const input of [
      'https://invalid.example/file.png',
      'A'.repeat(48000),
      btoa('<svg/>'),
      btoa(atob(png).slice(0, 16) + '\x00\x00\x02\x01' + atob(png).slice(20)),
    ]) {
      expect(() => logoUrl(input)).toThrow();
    }
  });
  it('码值必须来自单据编号或已选的单头字段', () => {
    expect(() => verifyGraphics(template)).not.toThrow();
    expect(() => verifyGraphics({ ...template, qrField: 'hidden' })).toThrow();
    expect(() => verifyGraphics({ ...template, purpose: 'REPORT' })).toThrow();
  });
});
