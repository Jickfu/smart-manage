import { expect, it } from 'vitest';
import { actionLabel, documentNumberLabel } from './presentation';

it('保留审批时的单据编号，仅在有可见的新编号时追加显示', () => {
  expect(documentNumberLabel('CC001')).toBe('CC001');
  expect(documentNumberLabel('CC001', null)).toBe('CC001');
  expect(documentNumberLabel('CC001', 'CC001')).toBe('CC001');
  expect(documentNumberLabel('CC001', 'CC002')).toBe('CC001（现为 CC002）');
});

it('旧版业务服务调用记录统一显示，普通日志操作保持原含义', () => {
  expect(actionLabel({ action: '业务动作成功' })).toBe('业务服务调用成功');
  expect(actionLabel({ action: '业务服务调用成功' })).toBe('业务服务调用成功');
  expect(actionLabel({ action: '改派' })).toBe('改派');
  expect(actionLabel({ action: 'APPROVED' })).toBe('已通过');
});
