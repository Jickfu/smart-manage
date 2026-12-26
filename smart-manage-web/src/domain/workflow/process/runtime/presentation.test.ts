import { expect, it } from 'vitest';
import { documentNumberLabel } from './presentation';

it('保留审批时的单据编号，仅在有可见的新编号时追加显示', () => {
  expect(documentNumberLabel('CC001')).toBe('CC001');
  expect(documentNumberLabel('CC001', null)).toBe('CC001');
  expect(documentNumberLabel('CC001', 'CC001')).toBe('CC001');
  expect(documentNumberLabel('CC001', 'CC002')).toBe('CC001（现为 CC002）');
});
