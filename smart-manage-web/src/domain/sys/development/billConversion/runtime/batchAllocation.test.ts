import { describe, expect, it } from 'vitest';
import { allocationPlan, type Allocation } from './batchAllocation';
import type { QuantityEntry } from './types';

const line = {
  id: '9',
  position: 1,
  label: '轴承',
  quantity: '12',
  used: '2',
  remaining: '10.000001',
};
const entry: QuantityEntry = {
  sourceEntryId: 'items',
  sourceEntryName: '采购明细',
  targetEntryId: 'orders',
  targetEntryName: '物料',
  fieldName: '数量',
  precision: 18,
  scale: 6,
  rows: [line],
};
const params = [{ fieldId: 'supplier', name: '供应商', type: 'REFERENCE', scope: 'head' }];
function part(amount: string, id = '1'): Allocation {
  return {
    key: id,
    source: { id, number: 'SQ' + id, version: 2 },
    selected: true,
    row: line,
    amount,
    values: { supplier: { id: '100', name: '一厂' } },
  };
}
describe('多源分配', () => {
  it('不同单据独立计量，拆分合计保留六位精度，引用只传稳定身份', () => {
    const plan = allocationPlan(
      entry,
      [part('5.0000000'), part('5.000001'), part('10', '2')],
      params,
    );
    expect(plan.error).toBeUndefined();
    expect(plan.parts.map((item) => item.quantity)).toEqual(['5', '5.000001', '10']);
    expect(plan.parts[0]?.parameters).toEqual({ supplier: '100' });
  });
  it('同一源行拆分后的总额不能超过剩余量', () => {
    expect(allocationPlan(entry, [part('5.000001'), part('5.000001')], params).error).toMatch(
      /拆分合计/,
    );
  });
  it('未勾选的行不计量，缺少引用时指出源单、行号和字段', () => {
    const missing = { ...part('1'), values: {} };
    expect(allocationPlan(entry, [{ ...missing, selected: false }], params).parts).toEqual([]);
    expect(allocationPlan(entry, [missing], params).error).toMatch(/SQ1.*1 行.*供应商/);
  });
});
