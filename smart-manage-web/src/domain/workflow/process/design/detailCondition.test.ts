import { expect, it } from 'vitest';
import {
  availableDetails,
  availableFields,
  conditionError,
  previewCondition,
  trialVariables,
} from './model';
import type { Business, Condition, DetailRule } from './types';
import { travel } from './__fixtures__/business';

const business: Business = {
  ...travel,
  conditionFields: { total: 'NUMBER' },
  detailFields: { entries: { item: 'TEXT', amount: 'NUMBER', costDate: 'TEXT' } },
  detailLabels: {
    entries: '预计费用明细',
    'entries.item': '费用项目',
    'entries.amount': '预计金额',
    'entries.costDate': '费用日期',
  },
};
const fields = availableFields(business);
const details = availableDetails(business);
const filter: Condition = {
  logic: 'AND',
  rules: [
    { field: 'item', operator: 'EQ', value: '交通' },
    { field: 'amount', operator: 'GE', value: '200' },
  ],
};
const group = (rule: DetailRule): Condition => ({ logic: 'AND', rules: [rule] });

it('最小值与最大值可按空值判断，计数和合计必须与数值比较', () => {
  for (const aggregate of ['MIN', 'MAX', 'COUNT', 'SUM'] as const) {
    const rule = group({
      collection: 'entries',
      aggregate,
      field: 'amount',
      operator: 'NOT_EMPTY',
    });
    const error = conditionError(rule, fields, details);
    if (aggregate === 'MIN' || aggregate === 'MAX') expect(error).toBeUndefined();
    else expect(error).toContain('比较方式');
  }
});

it.each(['ANY', 'ALL'] as const)('%s 在同一明细行中判断整组条件，摘要保留关联关系', (aggregate) => {
  const rule: DetailRule = { collection: 'entries', aggregate };
  expect(conditionError(group(rule), fields, details)).toContain('同行判断');
  rule.filter = filter;
  expect(conditionError(group(rule), fields, details)).toBeUndefined();
  expect(previewCondition(group(rule), fields, details)).toContain(
    '（费用项目 等于 “交通” 且 预计金额 大于等于 200）',
  );
  rule.filter = { logic: 'AND', rules: [{ field: 'total', operator: 'EMPTY' }] };
  expect(conditionError(group(rule), fields, details)).toContain('不存在');
  rule.filter = group({ collection: 'entries', aggregate: 'ANY', filter });
  expect(conditionError(group(rule), fields, details)).toContain('明细集合不可用');
});
it.each(['SUM', 'MIN', 'MAX'] as const)('%s 支持先筛选后按数值字段汇总', (aggregate) => {
  const rule: DetailRule = {
    collection: 'entries',
    aggregate,
    field: 'item',
    operator: 'GT',
    value: '300',
  };
  expect(conditionError(group(rule), fields, details)).toContain('数值明细字段');
  rule.field = 'amount';
  expect(conditionError(group(rule), fields, details)).toBeUndefined();
  rule.filter = filter;
  expect(conditionError(group(rule), fields, details)).toBeUndefined();
  expect(previewCondition(group(rule), fields, details)).toContain(
    '预计费用明细（费用项目 等于 “交通” 且 预计金额 大于等于 200）的预计金额',
  );
  rule.value = '30x';
  expect(conditionError(group(rule), fields, details)).toContain('十进制');
});
it('计数无需统计字段，须提供比较方式和阈值。没有样例行时显式发送空集合', () => {
  const rule: DetailRule = { collection: 'entries', aggregate: 'COUNT', operator: 'EMPTY' };
  expect(conditionError(group(rule), fields, details)).toContain('比较方式');
  rule.operator = 'GE';
  rule.value = '1';
  expect(conditionError(group(rule), fields, details)).toBeUndefined();
  expect(previewCondition(group(rule), fields, details)).toBe('预计费用明细的行数 大于等于 1');
  expect(trialVariables(business, { total: '250' })).toEqual({ total: '250', entries: '[]' });
});
it('单头与明细按各自的字段路径显示常量名称，同类型字段比较仍引用字段', () => {
  const source: Business = {
    ...business,
    conditionFields: { item: 'TEXT', code: 'TEXT' },
    conditionLabels: { item: '项目类别', code: '备用编码' },
    fieldHints: {
      item: { kind: 'ENUM', options: [{ value: 'A', label: '差旅', disabled: false }] },
      'entries.item': { kind: 'ENUM', options: [{ value: 'A', label: '交通', disabled: false }] },
    },
  };
  const head = availableFields(source);
  const rows = availableDetails(source);
  const condition: Condition = {
    logic: 'AND',
    rules: [
      { field: 'item', operator: 'EQ', value: 'A' },
      { field: 'item', operator: 'NE', valueField: 'code' },
      {
        collection: 'entries',
        aggregate: 'ANY',
        filter: { logic: 'AND', rules: [{ field: 'item', operator: 'EQ', value: 'A' }] },
      },
    ],
  };
  expect(conditionError(condition, head, rows)).toBeUndefined();
  const summary = previewCondition(condition, head, rows);
  expect(summary).toContain('单据 · 项目类别 等于 “差旅”');
  expect(summary).toContain('单据 · 项目类别 不等于 单据 · 备用编码');
  expect(summary).toContain('费用项目 等于 “交通”');
});
