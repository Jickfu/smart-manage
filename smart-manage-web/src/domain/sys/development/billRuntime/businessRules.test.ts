import { describe, expect, it } from 'vitest';
import { referenceExamplePage, ruleReferenceExamples } from './billSample';
import {
  businessPlan,
  fieldRuleState,
  inspectRules,
  readableBusinessRules,
  type BillRule,
} from './businessRules';
import { createBillFormRules, type FormAccess } from './billFormRules';
import {
  buildBillCommand,
  formValuesFor,
  initialBillValues,
  missingSubmitField,
} from './billValues';
import type { BillDefinition, BillRecord } from './types';
import { bindRuleExpression, ruleColumns } from '../billDesign/ruleOptions';
import { encodePackage } from '../billDesign/transfer';
import { ruleEvaluation } from './ruleEvaluation';

const base: BillRule = {
  id: 'limit',
  name: '超标说明',
  targetId: 'note',
  action: 'REQUIRED',
  stage: 'SUBMIT',
  match: 'ALL',
  enabled: true,
  conditions: [
    { fieldId: 'item', property: 'number', operator: 'EQ', literal: 'HOTEL' },
    { fieldId: 'amount', operator: 'GT', literal: '500.00' },
  ],
};
const duration: BillRule = {
  id: 'length',
  name: '计算天数',
  targetId: 'days',
  action: 'ASSIGN',
  enabled: true,
  match: 'ALL',
  conditions: [{ fieldId: 'end', operator: 'NOT_EMPTY' }],
  whenTrue: {
    kind: 'FUNCTION',
    key: 'daysBetween.v1',
    arguments: [
      { kind: 'FIELD', fieldId: 'start' },
      { kind: 'FIELD', fieldId: 'end' },
    ],
  },
  whenFalse: { kind: 'LITERAL', literal: '0' },
};
function definition(): BillDefinition {
  return {
    objectKey: 'demo.office.travel',
    name: '出差申请',
    listFields: [],
    operations: ['save', 'submit'],
    plugins: [],
    layout: { id: 'root', type: 'Flex', children: [] },
    entities: [
      {
        id: 'header',
        key: 'head',
        name: '单头',
        fields: [
          { id: 'start', key: 'start', name: '开始日期', type: 'DATE' },
          {
            id: 'total',
            key: 'total',
            name: '总天数',
            type: 'INTEGER',
            rules: { sumFieldId: 'days' },
          },
        ],
      },
      {
        id: 'entry',
        key: 'lines',
        name: '预计费用',
        fields: [
          { id: 'end', key: 'end', name: '结束日期', type: 'DATE' },
          { id: 'days', key: 'days', name: '天数', type: 'INTEGER' },
          { id: 'amount', key: 'amount', name: '金额', type: 'DECIMAL' },
          { id: 'item', key: 'item', name: '费用项目', type: 'BASIC', category: 'COST' },
          { id: 'note', key: 'note', name: '备注', type: 'TEXT' },
        ],
      },
    ],
    rules: [base, duration],
  };
}
function line(amount: string, end: string | null) {
  return {
    values: {
      amount,
      end,
      days: '99',
      note: null,
      item: { id: '80', name: '住宿费', number: 'HOTEL' },
    },
  };
}
function sample() {
  return {
    values: { start: '2030-01-01', total: '12' },
    entries: { lines: [line('500.00', '2030-01-01'), line('500.01', '2030-01-04')] },
  };
}

function formFor(store: Record<string, unknown>): FormAccess {
  const read = (path: unknown[]) =>
    path.reduce<Record<string, unknown>>(
      (item, key) => item[String(key)] as Record<string, unknown>,
      store,
    );
  return {
    getFieldValue: (path) => read(Array.isArray(path) ? path : [path]),
    setFieldValue: (path, value) => {
      const keys = Array.isArray(path) ? path : [path];
      read(keys.slice(0, -1))[String(keys.at(-1))] = value;
    },
  };
}
describe('单据业务规则', () => {
  it('子行按稳定键读取父字段，父行合计只取自己的子行', () => {
    const model = definition();
    model.entities.push({
      id: 'schedules',
      key: 'plans',
      name: '分期',
      parentEntryId: 'entry',
      fields: [
        { id: 'plannedDays', key: 'days', name: '分期天数', type: 'INTEGER' },
        { id: 'copiedAmount', key: 'amount', name: '上级金额', type: 'DECIMAL' },
      ],
    });
    const columns = ruleColumns(model.entities);
    const total = bindRuleExpression(
      'sum(plans.days)',
      columns,
      columns.find((item) => item.value === 'days')!,
      [],
    );
    const copied = bindRuleExpression(
      'lines.amount',
      columns,
      columns.find((item) => item.value === 'copiedAmount')!,
      [],
    );
    expect(total.error).toBeUndefined();
    expect(copied.error).toBeUndefined();
    model.rules = [
      { ...duration, conditions: [], whenTrue: total.value, whenFalse: null },
      {
        ...duration,
        id: 'copy',
        targetId: 'copiedAmount',
        conditions: [],
        whenTrue: copied.value,
        whenFalse: null,
      },
    ];
    const first = { id: '71', values: { amount: '6' } };
    const second = { clientKey: 'next', values: { amount: '5' } };
    const plans = [
      { parentRowKey: 'next', values: { days: '4' } },
      { parentRowId: '71', values: { days: '2' } },
      { parentRowKey: 'next', values: { days: '1' } },
    ];
    const plan = businessPlan(model);
    const scope = ruleEvaluation(plan.columns!, plan.steps!, {
      values: {},
      entries: { lines: [first, second], plans },
    });
    expect(scope.read('days', first.values)).toBe('2');
    expect(scope.read('days', second.values)).toBe('5');
    expect(plans.map((row) => scope.read('copiedAmount', row.values))).toEqual(['5', '6', '5']);
  });

  it.each(['HIDE', 'LOCK'] as const)(
    '%s 还原引用和仍在跟随的属性，保留手填值与既有行快照',
    (action) => {
      const model = definition();
      model.rules = [
        {
          ...base,
          action,
          stage: undefined,
          targetId: 'item',
          conditions: [{ fieldId: 'amount', operator: 'GT', literal: '100' }],
        },
      ];
      const detail = model.entities[1]!;
      detail.fields.find((field) => field.id === 'note')!.rules = {
        defaultSource: 'REFERENCE',
        defaultFieldId: 'item',
        referenceProperty: 'number',
      };
      const previous: BillRecord = {
        id: '1',
        number: '1',
        version: 2,
        values: { start: null, total: '0' },
        entries: {
          lines: [
            {
              id: '22',
              values: { item: '81', note: '旧备注' },
              labels: { item: '交通费', 'item.number': 'RAIL' },
            },
          ],
        },
      };
      const current = line('110', null).values;
      const rows = [
        { values: { ...current, note: 'HOTEL' } },
        { id: '22', values: { ...current, note: 'HOTEL' } },
        { values: { ...current, note: '手填' } },
      ];
      const store = { values: { start: null, total: '0' }, entries: { lines: rows } };
      createBillFormRules(model, previous)(formFor(store));
      expect(rows.map((row) => [row.values.item?.id, row.values.note])).toEqual([
        [undefined, null],
        ['81', '旧备注'],
        [undefined, '手填'],
      ]);
    },
  );

  it('可编辑的同行默认值等计算完再带出一次，后续重算不覆盖手填和清空', () => {
    const model = definition();
    const detail = model.entities[1]!;
    detail.fields.unshift({
      id: 'suggested',
      key: 'suggested',
      name: '申报天数',
      type: 'INTEGER',
      rules: { defaultSource: 'FIELD', defaultFieldId: 'days' },
    });
    const store = initialBillValues(model, '2030-01-01');
    store.values.start = '2030-01-01';
    const values = formValuesFor(detail, undefined, '2030-01-01', model);
    values.end = '2030-01-04';
    const form = formFor({ ...store, entries: { lines: [{ values }] } });
    const apply = createBillFormRules(model);
    apply(form);
    expect(values).toMatchObject({ days: '3', suggested: '3' });
    values.suggested = '5';
    values.end = '2030-01-05';
    apply(form);
    expect(values).toMatchObject({ days: '4', suggested: '5' });
    values.suggested = null;
    apply(form);
    expect(values.suggested).toBeNull();
  });

  it('依赖服务端结果的默认值等待后端补齐，清空和已有单据仍提交原值', () => {
    const model = definition();
    model.entities[0]!.fields.push(
      { id: 'code', key: 'code', name: '计算编码', type: 'TEXT' },
      {
        id: 'alias',
        key: 'alias',
        name: '别名',
        type: 'TEXT',
        rules: { defaultSource: 'FIELD', defaultFieldId: 'code', submitRequired: true },
      },
    );
    model.rules = [
      {
        ...duration,
        targetId: 'code',
        conditions: [],
        whenTrue: { kind: 'FUNCTION', key: 'server.v1', arguments: [] },
        whenFalse: undefined,
      },
    ];
    const revision = { objectKey: model.objectKey, publishedVersion: 1, expectedOrgId: '1' };
    const store = initialBillValues(model, '2030-01-01');
    const run = createBillFormRules(model);
    run(formFor(store));
    const pending = buildBillCommand(model, revision, store);
    expect(pending.values).not.toHaveProperty('alias');
    expect(missingSubmitField(model, pending)).toBeUndefined();
    store.values.alias = null;
    run(formFor(store));
    const cleared = buildBillCommand(model, revision, store);
    expect(cleared.values.alias).toBeNull();
    expect(missingSubmitField(model, cleared)).toContain('别名');
    const previous: BillRecord = {
      id: '1',
      number: '1',
      version: 2,
      values: { alias: '旧值', code: 'A' },
      entries: { lines: [] },
    };
    const existing = initialBillValues(model, '2030-01-01', previous);
    createBillFormRules(model, previous)(formFor(existing));
    expect(buildBillCommand(model, revision, existing, previous).values.alias).toBe('旧值');
  });

  it.each(['LOCK', 'HIDE', 'REQUIRED'] as const)(
    '脚本结果未确定不提前执行 %s，也不触发原有字段约束',
    (action) => {
      const model = definition();
      model.entities[0]!.fields.push({
        id: 'script',
        key: 'script',
        name: '整理结果',
        type: 'TEXT',
      });
      const note = model.entities[1]!.fields.find((field) => field.id === 'note')!;
      model.entities[1]!.fields.push({
        id: 'copy',
        key: 'copy',
        name: '整理结果副本',
        type: 'TEXT',
      });
      note.rules = {
        visibleWhen: { fieldId: 'copy', operator: 'NOT_EMPTY' },
        readOnlyWhen: { fieldId: 'copy', operator: 'EMPTY' },
        requiredWhen: { fieldId: 'copy', operator: 'EMPTY' },
      };
      model.rules = [
        {
          ...duration,
          id: 'normalize',
          name: '整理文本',
          targetId: 'script',
          conditions: [],
          whenTrue: {
            kind: 'FUNCTION',
            key: 'normalizeText.v1',
            arguments: [{ kind: 'LITERAL', literal: ' abc ' }],
          },
          whenFalse: undefined,
        },
        {
          ...duration,
          id: 'propagate',
          name: '传入分录',
          targetId: 'copy',
          conditions: [],
          whenTrue: { kind: 'FIELD', fieldId: 'script' },
          whenFalse: undefined,
        },
        {
          ...base,
          action,
          stage: action === 'REQUIRED' ? 'SAVE' : undefined,
          conditions: [{ fieldId: 'copy', operator: 'EMPTY' }],
        },
      ];
      const store = sample();
      Object.assign(store.entries.lines[0]!.values, { note: '手工录入' });
      createBillFormRules(model)(formFor(store));
      expect(store.entries.lines[0]!.values.note).toBe('手工录入');
      const state = fieldRuleState(model, note)!;
      expect(state(store.values, store.entries.lines[1]!.values, store.entries)).toMatchObject({
        hidden: false,
        readOnly: false,
        required: false,
      });
      expect(inspectRules(model, store, false)).toMatchObject({ incomplete: true });
      expect(inspectRules(model, store, false).issue).toBeUndefined();
    },
  );

  it('引用未解析时按行等待，保留已有结果和合计，解析后再应用确定的分支', () => {
    const model = definition();
    model.rules = [
      {
        ...duration,
        conditions: [{ fieldId: 'item', property: 'number', operator: 'EQ', literal: 'HOTEL' }],
      },
      { ...base, stage: 'SAVE', conditions: [{ fieldId: 'days', operator: 'GT', literal: '1' }] },
    ];
    const store = sample();
    const [first, second] = store.entries.lines;
    const note = model.entities[1]!.fields.find((field) => field.id === 'note')!;
    const state = fieldRuleState(model, note)!;
    first!.values.item = { id: '80', name: '', number: '' };
    const run = createBillFormRules(model);
    const form = formFor(store);
    run(form);
    expect(first!.values.days).toBe('99');
    expect(second!.values.days).toBe('3');
    expect(store.values.total).toBe('12');
    expect(state(store.values, first!.values, store.entries).required).toBe(false);
    expect(state(store.values, second!.values, store.entries).required).toBe(true);
    expect(inspectRules(model, store, false).issue?.path).toEqual([
      'entries',
      'lines',
      1,
      'values',
      'note',
    ]);
    first!.values.item = { id: '80', name: '火车', number: 'RAIL' };
    run(form);
    expect(first!.values.days).toBe('0');
    expect(store.values.total).toBe('3');
  });

  it('只解析公开字段和登记函数，错误保留位置，键盘录入后保存字段身份', () => {
    const columns = ruleColumns(definition().entities);
    const target = columns.find((item) => item.value === 'total')!;
    expect(bindRuleExpression('sum(lines.days)', columns, target, []).value).toEqual({
      kind: 'SUM',
      fieldId: 'days',
    });
    expect(bindRuleExpression('lines.days', columns, target, []).error).toContain('第 1 个字符');
    expect(bindRuleExpression('sum(lines.days);', columns, target, []).error).toContain(
      '第 16 个字符',
    );
    expect(bindRuleExpression('unknown.v1(2)', columns, target, []).error).toContain('函数不可用');
  });
  it('使用公开属性及精确金额定位超标项，排序后重新按行定位，暂存不校验提交规则', () => {
    const model = definition();
    const store = sample();
    expect(inspectRules(model, store, false).issue).toBeUndefined();
    expect(inspectRules(model, store, true).issue?.path).toEqual([
      'entries',
      'lines',
      1,
      'values',
      'note',
    ]);
    store.entries.lines.reverse();
    expect(inspectRules(model, store, true).issue?.message).toContain('预计费用第1行');
    store.entries.lines[0]!.values.item.number = 'RAIL';
    expect(inspectRules(model, store, true).issue).toBeUndefined();
  });
  it('先算当前行，再算单头，主动清空只更新命中的分录', () => {
    const model = definition();
    const store = sample();
    const run = createBillFormRules(model);
    const form = formFor(store);
    run(form);
    expect(store.entries.lines.map((row) => row.values.days)).toEqual(['0', '3']);
    expect(store.values.total).toBe('3');
    store.entries.lines[1]!.values.end = null;
    run(form, { entries: { lines: [undefined, { values: { end: null } }] } });
    expect(store.values.total).toBe('0');
    expect(fieldRuleState(model, model.entities[1]!.fields[1]!)?.(store.values, {}).readOnly).toBe(
      true,
    );
  });
  it('明细计算完成后再执行已有的字段显示条件，不按旧天数清除输入', () => {
    const model = definition();
    const field = model.entities[1]!.fields.find((item) => item.id === 'note')!;
    field.rules = { visibleWhen: { fieldId: 'days', operator: 'EQ', value: '3' } };
    const store = sample();
    for (const line of store.entries.lines) Object.assign(line.values, { note: '保留原因' });
    createBillFormRules(model)(formFor(store));
    expect(store.entries.lines.map((line) => line.values.note)).toEqual([null, '保留原因']);
  });

  it('检测跨既有汇总和明细公式的环，并拒绝不完整的外部节点', () => {
    const model = definition();
    expect(readableBusinessRules(model.rules)).toBe(true);
    expect(JSON.parse(encodePackage(model)).schemaVersion).toBe(6);
    expect(
      readableBusinessRules([{ ...duration, whenTrue: { kind: 'FUNCTION', arguments: [null] } }]),
    ).toBe(false);
    model.rules = [{ ...duration, conditions: [{ fieldId: 'total', operator: 'EMPTY' }] }];
    expect(businessPlan(model).error).toContain('总天数 → 天数 → 总天数');
  });
});

it('预览只补充已启用规则引用的示例，可按编码选择并命中明细条件', () => {
  const model = definition();
  model.rules = [
    base,
    { ...base, id: 'same' },
    {
      ...base,
      id: 'hidden',
      enabled: false,
      conditions: [{ fieldId: 'item', property: 'number', operator: 'EQ', literal: 'AIR' }],
    },
  ];
  const field = model.entities[1]!.fields.find((item) => item.id === 'item')!;
  const choices = ruleReferenceExamples(model).get(field.id);
  expect(choices?.map((item) => item.number)).toEqual(['001', 'HOTEL']);
  const result = referenceExamplePage(field, choices, 1, 1, 'hotel');
  expect(result.total).toBe(1);
  expect(referenceExamplePage(field, choices, 2, 1).records).toEqual(result.records);
  const store = sample();
  const item = result.records[0]!;
  Object.assign(store.entries.lines[1]!.values, { item });
  expect(inspectRules(model, store, true).issue?.message).toContain('第2行');
});

it('预览按依赖显示计算和提交校验，区分判定、跳过与未执行，正式提交不收集明细', () => {
  const model = definition();
  const store = sample();
  store.entries.lines[0]!.values.item.number = 'AIR';
  const preview = inspectRules(model, store, true, 'preview');
  expect(preview.trace[0]).toContain('计算天数');
  expect(preview.trace[2]).toContain('费用项目 不成立，2. 金额 跳过');
  expect(preview.trace[3]).toContain('费用项目 成立，2. 金额 成立');
  expect(preview.issue?.message).toContain('第2行');
  expect(inspectRules(model, store, true).trace).toEqual([]);
  const empty = inspectRules(model, { entries: {} }, false, 'preview');
  expect(empty.trace).toEqual(['预计费用 / 计算天数 · 无分录，未执行', '超标说明 · 仅提交时校验']);
});
