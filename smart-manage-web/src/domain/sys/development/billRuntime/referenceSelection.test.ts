import { describe, expect, it, vi } from 'vitest';
import { createBillFormHandlers } from './useBillFormHandlers';
import { businessPlan } from './businessRules';
import { buildBillCommand, formValuesFor } from './billValues';
import { confirmEntryCarry } from './referenceCarry';
import { matchesSelection, missingSelectionInput, selectionContext } from './referenceSelection';
import { encodePackage } from '../billDesign/transfer';
import type { FormAccess } from './billFormRules';
import type { BillDefinition, BillField } from './types';

const project: BillField = {
  id: 'headProject',
  key: 'project',
  type: 'REFERENCE',
  target: 'BILL',
  name: '项目',
  objectRef: {
    objectKey: 'demo.office.project',
    version: 1,
    properties: [{ id: 'field:limit', name: '上限', type: 'DECIMAL' }],
  },
};
const amount: BillField = { id: 'total', key: 'amount', type: 'DECIMAL', name: '总预算' };
const cost: BillField = { id: 'cost', key: 'amount', type: 'DECIMAL', name: '本行金额' };
const item: BillField = {
  ...project,
  id: 'rowProject',
  key: 'item',
  name: '分录项目',
  rules: {
    selection: {
      base: {
        match: 'ALL',
        conditions: [
          { attribute: 'field:limit', operator: 'GE', fieldId: 'cost' },
          {
            attribute: 'field:limit',
            operator: 'LE',
            fieldId: 'headProject',
            property: 'field:limit',
          },
        ],
      },
      branches: [
        {
          name: '大额',
          enabled: true,
          when: {
            match: 'ALL',
            conditions: [{ attribute: 'total', operator: 'GE', value: '6000' }],
          },
          thenGroup: {
            match: 'ANY',
            conditions: [
              { attribute: 'number', operator: 'PREFIX', value: 'HZ' },
              { attribute: 'name', operator: 'CONTAINS', value: '杭州' },
            ],
          },
          elseGroup: {
            match: 'ALL',
            conditions: [{ attribute: 'number', operator: 'EQ', value: 'SH' }],
          },
        },
      ],
    },
  },
};
const notes: BillField = {
  id: 'notes',
  key: 'notes',
  name: '项目名称',
  type: 'TEXT',
  rules: {
    defaultSource: 'REFERENCE',
    defaultFieldId: project.id,
    referenceProperty: 'name',
    onlyEmpty: true,
  },
};
const target: BillField = {
  ...notes,
  id: 'number',
  key: 'number',
  name: '项目编码',
  rules: { ...notes.rules, onlyEmpty: false, referenceProperty: 'number' },
};
const model: BillDefinition = {
  objectKey: 'demo.office.test',
  name: '差旅申请',
  layout: { id: 'root', type: 'Flex', children: [] },
  entities: [
    { id: 'head', key: 'head', name: '申请', fields: [project, amount] },
    { id: 'detail', key: 'fees', name: '费用明细', fields: [cost, item, notes, target] },
  ],
  listFields: [],
  plugins: [],
  operations: ['save'],
};
const east = { id: '10', name: '杭州项目', number: 'HZ', properties: { 'field:limit': '6000.00' } };
const north = { id: '20', name: '上海项目', number: 'SH', properties: { 'field:limit': '500.00' } };

function mockForm(store: Record<string, unknown>): FormAccess {
  type Part = Record<string, unknown>;
  const read = (path: unknown[]) =>
    path.reduce<Part>((parent, key) => parent?.[String(key)] as Part, store);
  return {
    getFieldValue: (path) => read(Array.isArray(path) ? path : [path]),
    setFieldValue: (path, value) => {
      const keys = Array.isArray(path) ? path : [path];
      let parent = store;
      for (const key of keys.slice(0, -1)) parent = (parent[String(key)] ??= {}) as Part;
      parent[String(keys.at(-1))] = value;
    },
  };
}

describe('项目选择与分录字段携带', () => {
  it.each([true, false])(
    '新增分录按单头引用初始化，再填入同行默认值，接收字段在前=%s',
    (receiverFirst) => {
      const definition = structuredClone(model);
      const detail = definition.entities[1]!;
      const alias: BillField = {
        id: 'alias',
        key: 'alias',
        name: '费用说明',
        type: 'TEXT',
        rules: { defaultSource: 'FIELD', defaultFieldId: notes.id },
      };
      detail.fields = receiverFirst ? [notes, alias] : [alias, notes];
      const values = formValuesFor(detail, undefined, '2030-05-01', definition);
      const store = { values: { project: east }, entries: { fees: [{ id: undefined, values }] } };
      createBillFormHandlers(definition).change!({ entries: store.entries }, mockForm(store));
      expect(values).toEqual({ notes: '杭州项目', alias: '杭州项目' });
    },
  );

  it('运行页只按基本条件提示必填，列表同步需要全部来源的唯一值', () => {
    const published = {
      ...item,
      rules: {
        selectionInputs: { cost: true, headProject: true, total: false },
        selectionForList: true,
      },
    };
    const values = { cost: '0', headProject: east.id };
    expect(missingSelectionInput(item, values, false)).toBeUndefined();
    expect(missingSelectionInput(published, values, false)).toBeUndefined();
    expect(missingSelectionInput(published, values, true)).toBe('total');
    expect(missingSelectionInput(published, { ...values, total: 0 }, true)).toBeUndefined();
    expect(missingSelectionInput(published, { ...values, cost: ' ' }, false)).toBe('cost');
    expect(missingSelectionInput(item, undefined, true)).toBeUndefined();
  });
  it('按稳定标识区分同名金额，分支按实际金额计算，正式请求不信任引用投影', () => {
    const head = { project: east, amount: '6000' };
    const row = { amount: '500.00' };
    const detail = model.entities[1]!;
    const context = selectionContext(model, detail, item, head, row, true);
    expect(selectionContext(model, detail, item, head, row, false)).toEqual({
      headProject: '10',
      total: '6000',
      cost: '500.00',
    });
    expect(matchesSelection(item, east, model, context)).toBe(true);
    expect(matchesSelection(item, north, model, context)).toBe(false);
    expect(matchesSelection(item, north, model, { ...context, total: '0' })).toBe(true);
    expect(matchesSelection(item, east, model, { ...context, cost: '6000.01' })).toBe(false);
    expect(matchesSelection(item, east, model, { ...context, headProject: null })).toBe(false);
    expect(JSON.parse(encodePackage(model)).schemaVersion).toBe(8);
    const cycle = structuredClone(model);
    cycle.entities[0]!.fields[0]!.rules = {
      selection: {
        base: {
          match: 'ALL',
          conditions: [{ attribute: 'name', operator: 'EQ', fieldId: 'notes' }],
        },
      },
    };
    expect(businessPlan(cycle).error).toContain('循环');
  });

  it('单头引用按显隐恢复时，分录只还原跟随引用的属性，手工值与显式清空保留', () => {
    const definition = structuredClone(model);
    definition.entities[0]!.fields[0]!.rules = {
      visibleWhen: { fieldId: amount.id, operator: 'NOT_EMPTY' },
    };
    const rows = [
      { id: undefined, values: { number: east.number, notes: east.name } },
      { id: undefined, values: { number: '手填编码', notes: null } },
    ];
    const store = { values: { amount: null, project: east }, entries: { fees: rows } };
    const form = mockForm(store);
    createBillFormHandlers(definition).change!({ values: { amount: null } }, form);
    expect(store.values.project).toBeNull();
    expect(rows.map((row) => row.values)).toEqual([
      { number: null, notes: null },
      { number: '手填编码', notes: null },
    ]);
  });

  it('恢复单头时已有分录依持久化标识取原值，明确清空的空属性不随源单回退', () => {
    const definition = structuredClone(model);
    definition.entities[0]!.fields[0]!.rules = {
      readOnlyWhen: { fieldId: amount.id, operator: 'EMPTY' },
    };
    const handlers = createBillFormHandlers(definition, {
      id: '1',
      number: '001',
      version: 1,
      values: { project: north.id },
      labels: { 'project.number': north.number, 'project.name': north.name },
      entries: {
        fees: [
          { id: '12', values: { number: '12', notes: '历史备注' } },
          { id: '13', values: { number: '13', notes: '历史备注' } },
        ],
      },
    });
    const rows = [
      { id: '13', values: { number: null, notes: null }, cleared: { notes: true } },
      { id: '12', values: { number: null, notes: null } },
    ];
    const store = { values: { amount: null, project: null }, entries: { fees: rows } };
    handlers.change!({ values: { amount: null } }, mockForm(store));
    expect(rows.map((row) => row.values)).toEqual([
      { number: '13', notes: null },
      { number: '12', notes: '历史备注' },
    ]);
  });

  it('单头换选批量更新，显式清空随行移动，手工值和新行分别处理', async () => {
    const detail = model.entities[1]!;
    const rows = [
      { id: '12', values: { notes: '原备注', number: 'HZ' } },
      { id: '13', values: { notes: null as string | null, number: 'HZ' } },
    ];
    const store = { values: { project: east }, entries: { fees: rows } };
    const form = mockForm(store);
    const handlers = createBillFormHandlers(model);
    const confirm = vi.fn(async () => false);
    expect(await confirmEntryCarry(model, project, form, confirm)?.([north])).toBe(false);
    expect(confirm.mock.calls).toHaveLength(1);
    handlers.change!({ entries: { fees: [undefined, { values: { notes: null } }] } }, form);
    rows.reverse();
    store.values.project = north;
    handlers.change!({ values: { project: north } }, form);
    expect(rows.map((row) => row.values.notes)).toEqual([null, '原备注']);
    expect(rows.map((row) => row.values.number)).toEqual(['SH', 'SH']);
    const fresh = { values: formValuesFor(detail, undefined, '2030-05-01', model) };
    form.setFieldValue(['entries', 'fees', 2], fresh);
    handlers.change!(
      { entries: { fees: [undefined, undefined, { id: undefined, values: fresh.values }] } },
      form,
    );
    expect(fresh.values).toMatchObject({ number: 'SH', notes: '上海项目' });
    const result = buildBillCommand(
      model,
      { objectKey: model.objectKey, publishedVersion: 1, expectedOrgId: '1' },
      store,
    );
    expect(result.entries.fees?.[0]).not.toHaveProperty('cleared');
    expect(result.entries.fees?.[0]?.values.notes).toBeNull();
  });
});
