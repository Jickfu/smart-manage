import { describe, expect, it } from 'vitest';
import type { BillObjectDetail, BillObjectField } from '../billObject/types';
import {
  allowedOperators,
  compatible,
  quantityPairs,
  selectedRow,
  sourceRows,
  suggested,
} from './mappingModel';
import type { Entry, Rule } from './types';
import { designFor } from './ruleVersion';

const base: BillObjectField = {
  id: 'titleId',
  key: 'title',
  name: '标题',
  type: 'TEXT',
  required: true,
  writable: true,
  defaulted: false,
  target: null,
  category: null,
  options: [],
  referenceProperties: [],
  maxLength: 120,
  precision: null,
  scale: null,
};
const owner = {
  ...base,
  id: 'applicant',
  name: '申请人',
  key: 'owner',
  type: 'USER',
  target: 'USER',
  referenceProperties: ['id', 'name', 'number'],
};
const source: BillObjectDetail = {
  objectKey: 'demo.office.travel',
  name: '申请',
  version: 2,
  operations: ['QUERY', 'READ'],
  definitionSource: 'METADATA',
  fields: [base, owner, { ...owner, id: 'members', key: 'members', type: 'MULTI_REFERENCE' }],
  entries: [
    { id: 'items', key: 'lines', name: '费用明细', fields: [{ ...base, id: 'entryTitle' }] },
  ],
};

describe('映射来源范围', () => {
  it('空选择不能被解释成第一项系统摘要，引用投影只开放单选的声明属性', () => {
    const rows = sourceRows(source);
    expect(selectedRow(rows, { kind: 'FIELD' })).toBeUndefined();
    expect(selectedRow(rows, { kind: 'HEADER', key: 'number' })?.code).toBe('number');
    expect(rows.some((item) => item.value.scope === 'items')).toBe(false);
    expect(rows.some((item) => item.value.fieldId === 'members' && item.value.propertyId)).toBe(
      false,
    );
    expect(
      allowedOperators(
        selectedRow(rows, { kind: 'FIELD', scope: 'head', fieldId: 'applicant', propertyId: 'id' }),
      ),
    ).toEqual(['EMPTY', 'NOT_EMPTY']);
    expect(
      allowedOperators(
        selectedRow(rows, {
          kind: 'FIELD',
          scope: 'head',
          fieldId: 'applicant',
          propertyId: 'name',
        }),
      ),
    ).toContain('CONTAINS');
  });
  it('自动匹配只在已关联的同一实体内建议同键同型的空缺项', () => {
    const rows = sourceRows(source, 'items');
    expect(suggested(rows, 'targetLines', [base], [])).toEqual([]);
    const accepted = suggested(rows, 'targetLines', [base], [], 'items');
    expect(accepted[0]?.value).toEqual({ kind: 'FIELD', scope: 'items', fieldId: 'entryTitle' });
    expect(suggested(rows, 'targetLines', [base], accepted, 'items')).toEqual([]);
    expect(
      suggested(
        rows,
        'head',
        [
          { ...base, writable: false },
          { ...owner, target: 'ORG' },
        ],
        [],
      ),
    ).toEqual([]);
  });
  it('数量只接受同分录直接字段，支持同小数位和整数，排除小数位不符、引用属性和只读目标', () => {
    const decimal = { ...base, id: 'quantity', type: 'DECIMAL', scale: 2, precision: 18 };
    const integer = { ...base, id: 'count', type: 'INTEGER' };
    const from = { ...source, entries: [{ ...source.entries[0]!, fields: [decimal, integer] }] };
    const fields = [
      decimal,
      integer,
      { ...decimal, id: 'otherScale', scale: 3 },
      { ...decimal, id: 'readOnly', writable: false },
      { ...decimal, id: 'ref' },
      { ...decimal, id: 'other' },
    ];
    const to = { ...source, entries: [{ id: 'output', key: 'output', name: '目标', fields }] };
    const entry: Entry = { mode: 'EACH', sourceEntryId: 'items', targetEntryId: 'output' };
    const rule: Rule = {
      ...designFor(from, to).rule,
      entries: [entry],
      mappings: fields.map((field) => ({
        target: { scope: 'output', fieldId: field.id },
        onNull: 'ERROR',
        value: {
          kind: 'FIELD',
          scope: field.id === 'other' ? 'head' : 'items',
          fieldId: field.type === 'INTEGER' ? 'count' : 'quantity',
          propertyId: field.id === 'ref' ? 'limit' : undefined,
        },
      })),
    };
    expect(quantityPairs(entry, rule, from, to).map((pair) => pair.value)).toEqual([
      'quantity',
      'count',
    ]);
    expect(quantityPairs({ ...entry, mode: 'EMPTY' }, rule, from, to)).toEqual([]);
  });
  it('枚举必须兼容启用编码，基础资料分类及多选基数不可互换', () => {
    expect(
      compatible(
        { type: 'ENUM', options: [{ value: 'A', label: '甲', disabled: false }] },
        { type: 'ENUM', options: [] },
      ),
    ).toBe(false);
    expect(compatible({ ...owner, type: 'MULTI_REFERENCE' }, owner)).toBe(false);
    expect(
      compatible(
        { ...owner, target: 'BASIC', category: 'A' },
        { ...owner, target: 'BASIC', category: 'B' },
      ),
    ).toBe(false);
    expect(compatible({ type: 'INTEGER' }, { type: 'DECIMAL' })).toBe(true);
  });
});
