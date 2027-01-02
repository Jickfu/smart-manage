import { describe, it, expect, vi } from 'vitest';
import {
  initialBillValues,
  initialFieldValue,
  formValuesFor,
  buildBillCommand,
  displayValue,
  referenceLabel,
  referenceValue,
  referencePropertyLabel,
  missingSubmitField,
} from './billValues';
import { compareField, fieldState, sumValues } from './fieldRules';
import { createBillFormHandlers } from './useBillFormHandlers';
import { createBillFormRules } from './billFormRules';
import { createBillListHandlers } from './useBillListHandlers';
import { decodePackage, encodePackage, readableDefinition } from '../billDesign/transfer';
import type { BillDefinition, BillField } from './types';

const condition = { fieldId: 'mode', operator: 'EQ', value: 'ROUND' } as const;
const mode: BillField = {
  id: 'mode',
  key: 'mode',
  column: 'mode',
  name: '行程',
  type: 'ENUM',
  options: [
    { value: 'ROUND', label: '往返' },
    { value: 'SINGLE', label: '单程' },
  ],
  rules: { defaultValue: 'SINGLE', submitRequired: true },
};
const returnDate: BillField = {
  id: 'back',
  key: 'back',
  column: 'back',
  name: '返程日',
  type: 'DATE',
  rules: { visibleWhen: condition, requiredWhen: condition },
};
const people: BillField = {
  id: 'people',
  key: 'people',
  column: 'people',
  name: '同行人',
  type: 'MULTI_REFERENCE',
  target: 'USER',
};
const head = {
  id: 'header',
  key: 'head',
  name: '单头',
  tableName: 't_demo_test',
  fields: [mode, returnDate, people],
};
const model: BillDefinition = {
  objectKey: 'demo.office.test',
  name: '差旅',
  entities: [head],
  layout: {
    type: 'Flex',
    id: 'root',
    children: [
      {
        type: 'Card',
        id: 'card',
        collapsible: true,
        children: [
          {
            id: 'panel',
            type: 'FieldPanel',
            children: head.fields.map((field) => ({
              id: 'editor_' + field.id,
              type: 'Field',
              fieldId: field.id,
            })),
          },
        ],
      },
    ],
  },
  listFields: ['mode'],
  operations: ['save', 'submit'],
  plugins: [],
};
const revision = { objectKey: model.objectKey, publishedVersion: 1, expectedOrgId: '1' };

describe('设计器与运行页的字段契约', () => {
  it('日期时间在传递定义时保持类型，按完整本地时间比较', () => {
    const back: BillField = { ...returnDate, type: 'DATETIME' };
    const timed = { ...model, entities: [{ ...head, fields: [mode, back, people] }] };
    const encoded = encodePackage(timed);
    expect(JSON.parse(encoded).schemaVersion).toBe(8);
    expect(decodePackage(encoded)).toEqual(timed);
    expect(compareField(back, '2030-05-02T00:00', '2030-05-02 00:00:00')).toBe(0);
    expect(compareField(back, '2030-05-01 23:59:59', '2030-05-02T00:00')).toBeLessThan(0);
    expect(compareField(back, '2030-05-02T00:00:00.000001', '2030-05-02 00:00:00')).toBeGreaterThan(
      0,
    );
  });
  it('引用状态带出原始值，列表翻译状态和布尔值，默认显示单号时避免重复', () => {
    const project: BillField = {
      id: 'project',
      key: 'projectId',
      name: '项目',
      target: 'BILL',
      type: 'REFERENCE',
      objectRef: {
        objectKey: 'demo.office.project',
        version: 1,
        properties: [
          { id: 'billStatus', name: '单据状态', type: 'TEXT' },
          { id: 'field:active', name: '启用', type: 'BOOLEAN' },
        ],
      },
      rules: { display: 'both' },
    };
    const row = {
      values: { projectId: '101' },
      labels: {
        'projectId.number': 'NO-1',
        'projectId.name': 'NO-1',
        'projectId.billStatus': 'B',
        'projectId.field:active': 'false',
        'projectId.field:hidden': '非公开',
      },
    };
    const values = formValuesFor({ ...head, fields: [project] }, row);
    expect(referenceLabel(project, { name: 'NO-1', number: 'NO-1' })).toBe('NO-1');
    expect(referenceValue(values.projectId, 'billStatus')).toBe('B');
    expect(referenceValue(values.projectId, 'field:hidden')).toBeNull();
    const derived = {
      ...project,
      id: 'copy',
      key: 'order',
      rules: { defaultSource: 'FIELD' as const, defaultFieldId: 'project' },
    };
    expect(initialFieldValue(derived, undefined, () => values.projectId)).toEqual({
      id: '101',
      name: '',
    });
    expect(referencePropertyLabel(project, 'billStatus', 'B')).toBe('已提交');
    expect(referencePropertyLabel(project, 'field:active', 'false')).toBe('否');
    expect(referencePropertyLabel(project, 'field:active', '引用已失效')).toBe('引用已失效');
    expect(referencePropertyLabel(project, 'field:endTime', '2031-02-04T09:30', 'DATETIME')).toBe(
      '2031-02-04 09:30:00',
    );
  });

  it('分录仅更新变更行，原样保留金额精度，汇总在属性带出后计算', () => {
    const amount: BillField = {
      id: 'cost',
      key: 'cost',
      type: 'DECIMAL',
      name: '费用',
      rules: {
        defaultSource: 'REFERENCE',
        defaultFieldId: 'order',
        referenceProperty: 'field:amount',
      },
    };
    const order: BillField = {
      id: 'order',
      key: 'bill',
      type: 'REFERENCE',
      name: '订单',
      target: 'BILL',
      objectRef: {
        objectKey: 'demo.office.order',
        version: 1,
        properties: [{ id: 'field:amount', name: '金额', type: 'DECIMAL' }],
      },
    };
    const total: BillField = {
      id: 'sum',
      key: 'sum',
      type: 'DECIMAL',
      name: '合计',
      rules: { sumFieldId: 'cost' },
    };
    const definition = {
      ...model,
      entities: [
        { ...head, fields: [total] },
        { id: 'items', key: 'lines', name: '费用明细', fields: [amount, order] },
      ],
    };
    const chosen = {
      id: '201',
      name: '订单',
      properties: { 'field:amount': '9007199254740991.10' },
    };
    const rows = [
      { values: { cost: '1.20', bill: null } },
      { values: { cost: '0.00', bill: chosen } },
    ];
    const form = {
      getFieldValue: (path: (number | string)[]) => {
        if (path.length === 2) return rows;
        const values = rows[Number(path[2])]!.values;
        return path.length === 4 ? values : values.bill;
      },
      setFieldValue: vi.fn((path: (number | string)[], value: string) => {
        if (path[0] === 'entries') rows[1]!.values.cost = value;
      }),
    };
    const handlers = createBillFormHandlers(definition);
    handlers.change!({ entries: { lines: [undefined, { values: { bill: chosen } }] } }, form);
    expect(form.setFieldValue.mock.calls).toEqual([
      [['entries', 'lines', 1, 'values', 'cost'], '9007199254740991.10'],
      [['values', 'sum'], '9007199254740992.30'],
    ]);
  });
  it('全空白文本与空值使用相同显隐和必填规则，非空文本不裁剪', () => {
    const text = {
      id: 'note',
      key: 'note',
      name: '备注',
      type: 'TEXT' as const,
      rules: { submitRequired: true },
    };
    const field = {
      ...returnDate,
      rules: { visibleWhen: { fieldId: text.id, operator: 'NOT_EMPTY' as const } },
    };
    const entity = { ...head, fields: [text, field] };
    const definition = { ...model, entities: [entity] };
    const values = { note: ' \t　\u001c' };
    expect(fieldState(field, entity, values).hidden).toBe(true);
    const command = buildBillCommand(definition, revision, { values });
    expect(command.values.note).toBeNull();
    expect(missingSubmitField(definition, command)).toContain('备注');
    for (const note of [' 说明 ', '\u00a0', '\u2007', '\u202f', '\ufeff']) {
      values.note = note;
      expect(fieldState(field, entity, values).hidden).toBe(false);
      expect(buildBillCommand(definition, revision, { values }).values.note).toBe(note);
    }
  });

  it('业务日期和同行来源变化只更新新行不可编辑的派生值，可编辑默认值不重复覆盖', () => {
    const fields: BillField[] = [
      {
        id: 'copy',
        key: 'copy',
        name: '日期副本',
        type: 'DATE',
        rules: { readOnly: true, defaultSource: 'FIELD', defaultFieldId: 'date' },
      },
      {
        id: 'date',
        key: 'date',
        name: '费用日期',
        type: 'DATE',
        rules: { readOnly: true, defaultSource: 'BIZ_DATE' },
      },
      {
        id: 'manual',
        key: 'manual',
        name: '手填日期',
        type: 'DATE',
        rules: { defaultSource: 'BIZ_DATE' },
      },
    ];
    const entity = { id: 'expenses', key: 'expenses', name: '费用', fields };
    const definition = { ...model, entities: [head, entity] };
    const original = '2030-01-03';
    const updated = '2030-01-04';
    const row = { values: formValuesFor(entity, undefined, original) };
    const snapshot = {
      id: '1',
      number: '1',
      version: 1,
      bizDate: original,
      billStatus: 'A',
      values: { mode: 'SINGLE' },
      entries: {
        expenses: [{ id: '50', values: { date: original, copy: original, manual: original } }],
      },
    };
    const initial = initialBillValues(definition, original, snapshot);
    const rows = [row, ...initial.entries.expenses!];
    const write = vi.fn();
    const apply = createBillFormRules(definition, snapshot);
    apply(
      {
        getFieldValue: (path) => {
          if (!Array.isArray(path)) return updated;
          if (path[0] === 'values') return initial.values;
          return path.length === 2 ? rows : rows[Number(path[2])]!.values;
        },
        setFieldValue: write,
      },
      { bizDate: updated },
    );
    expect(write.mock.calls).toEqual([
      [['entries', 'expenses', 0, 'values', 'date'], updated],
      [['entries', 'expenses', 0, 'values', 'copy'], updated],
    ]);
  });

  it('无权读取往返方式时保留返程日，由服务端判断条件；只读的空值仍按空值判断', () => {
    const restricted: BillField = { ...mode, access: 'HIDDEN', rules: undefined };
    const empty = { fieldId: mode.id, operator: 'EMPTY' } as const;
    const conditional = {
      ...returnDate,
      rules: { visibleWhen: condition, requiredWhen: empty, readOnlyWhen: empty },
    };
    const entity = { ...head, fields: [restricted, conditional] };
    const definition = { ...model, entities: [entity] };
    const values = formValuesFor(entity, { values: { back: '2030-01-10' } });
    expect(fieldState(conditional, entity, values)).toMatchObject({
      hidden: false,
      required: false,
      readOnly: false,
    });
    expect(buildBillCommand(definition, revision, { values }).values).toEqual({
      back: '2030-01-10',
    });
    const readable = {
      ...entity,
      fields: [{ ...mode, access: 'READ_ONLY' as const }, conditional],
    };
    expect(fieldState(conditional, readable, { mode: null })).toMatchObject({
      hidden: true,
      required: true,
      readOnly: true,
    });
    expect(fieldState(returnDate, readable, { mode: 'ROUND' }).required).toBe(true);
  });

  it('分录显隐条件依赖不可读字段时，联动不会还原或清空手动录入的值', () => {
    const lines = {
      id: 'entries',
      key: 'lines',
      name: '行程明细',
      fields: [{ ...mode, access: 'HIDDEN' as const, rules: undefined }, returnDate],
    };
    const definition = { ...model, entities: [{ ...head, fields: [people] }, lines] };
    const rows = [{ values: { back: '2030-01-10' } }, { values: { back: '2030-01-12' } }];
    const write = vi.fn();
    createBillFormRules(definition)({
      getFieldValue: (path) => {
        if (!Array.isArray(path) || path[0] !== 'entries') return;
        return path.length === 2 ? rows : rows[Number(path[2])]!.values;
      },
      setFieldValue: write,
    });
    expect(write).not.toHaveBeenCalled();
    expect(
      buildBillCommand(definition, revision, { entries: { lines: rows } }).entries.lines,
    ).toEqual(rows);
  });

  it('默认值仅初始化新单，枚举联动按业务值判断，清空后保持未填', () => {
    const initial = initialBillValues(model, '2030-01-01');
    expect(initial.values.mode).toBe('SINGLE');
    expect(fieldState(returnDate, head, initial.values)).toMatchObject({
      hidden: true,
      required: false,
    });
    expect(fieldState(returnDate, head, { mode: 'ROUND' })).toMatchObject({
      hidden: false,
      required: true,
    });
    expect(formValuesFor(head, { values: { mode: null } }).mode).toBeNull();
    initial.values.mode = undefined;
    const command = buildBillCommand(model, revision, initial);
    expect(command.values.mode).toBeNull();
    expect(missingSubmitField(model, command)).toContain('行程');
  });
  it('多选引用以字符串 ID 数组往返，按原顺序回显，空数组不会转换成逗号文本', () => {
    const record = {
      values: { people: ['9223372036854775806', '1'], mode: 'ROUND' },
      labels: { 'people.1.name': '李明', 'people.9223372036854775806.name': '张林' },
    };
    const values = formValuesFor(head, record);
    expect(displayValue(people, record)).toBe('张林、李明');
    expect(displayValue(mode, record)).toBe('往返');
    expect(buildBillCommand(model, revision, { values }).values.people).toEqual(
      record.values.people,
    );
    expect(buildBillCommand(model, revision, { values: { people: null } }).values.people).toEqual(
      [],
    );
  });
  it('金额比较与合计保持精度，数值相等不受小数尾零影响', () => {
    const amount = { ...mode, type: 'DECIMAL' as const };
    expect(sumValues(['9007199254740991.10', '-0.11', null], 2)).toBe('9007199254740990.99');
    expect(sumValues(['0.123'], 2)).toBeNull();
    expect(sumValues(['199.50'], 4, 2)).toBe('199.50');
    expect(sumValues(['0.0035', '0.0065'], 4, 2)).toBe('0.01');
    expect(sumValues(['-199.5010'], 4, 2)).toBe('-199.501');
    expect(sumValues(['1.00'], 2, 0)).toBe('1');
    expect(compareField(amount, '1.00', '1')).toBe(0);
    expect(fieldState(returnDate, { ...head, fields: [amount] }, { mode: '1.00' }).required).toBe(
      false,
    );
    expect(
      fieldState(
        { ...returnDate, rules: { requiredWhen: { ...condition, value: '1' } } },
        { ...head, fields: [amount] },
        { mode: '1.00' },
      ).required,
    ).toBe(true);
  });
  it('导入保留卡片、选项与条件，兼容原设计包并拒绝非法默认值和颜色', () => {
    expect(decodePackage(encodePackage(model))).toEqual(model);
    expect(decodePackage(JSON.stringify({ schemaVersion: 1, definition: model }))).toEqual(model);
    const changed = structuredClone(model);
    changed.layout.valueColor = 'url(example)';
    expect(readableDefinition(changed)).toBe(false);
    expect(
      readableDefinition({
        ...model,
        entities: [
          { ...head, fields: [{ ...mode, rules: { defaultValue: { name: 'unexpected' } } }] },
        ],
      }),
    ).toBe(false);
  });
});

describe('页面事件', () => {
  it('按指定触发字段执行带出，清空是值改变，程序赋值不再次派发', () => {
    const form = {
      getFieldValue: vi.fn((path: string[]) => (path.at(-1) === 'source' ? '填充值' : null)),
      setFieldValue: vi.fn(),
    };
    const fields = ['source', 'dest', 'trigger'].map((id) => ({
      id,
      key: id,
      name: id,
      type: 'TEXT' as const,
    }));
    const handlers = createBillFormHandlers({
      ...model,
      entities: [{ ...head, fields }],
      plugins: [
        {
          id: 'carry',
          key: 'copyEmpty',
          enabled: true,
          event: 'form.change',
          triggerId: 'trigger',
          bindings: { source: 'source', target: 'dest' },
        },
      ],
    });
    handlers.change!({ values: { source: '改变参数' } }, form);
    expect(form.setFieldValue).not.toHaveBeenCalled();
    handlers.change!({ values: { trigger: null } }, form);
    expect(form.setFieldValue.mock.calls).toEqual([[['values', 'dest'], '填充值']]);
  });
  it('分录事件仅修改所在行，列表事件与表单事件互相隔离', () => {
    const form = { getFieldValue: vi.fn(), setFieldValue: vi.fn() };
    const detail = {
      id: 'detail',
      key: 'costs',
      name: '费用',
      fields: [
        { ...mode, key: 'item', id: 'item' },
        { ...returnDate, key: 'date', id: 'date' },
      ],
    };
    const definition = {
      ...model,
      entities: [head, detail],
      plugins: [
        {
          id: 'remove',
          key: 'clearValue',
          enabled: true,
          event: 'form.change',
          triggerId: 'item',
          bindings: { target: 'date' },
        },
        {
          id: 'trim',
          key: 'trimKeyword',
          enabled: true,
          event: 'list.beforeQuery',
          bindings: {} as Record<string, string>,
        },
      ],
    };
    const handlers = createBillFormHandlers(definition);
    handlers.change!(
      {
        entries: {
          costs: [
            { id: '19', values: { item: 'trip', date: '2026-07-02' } },
            { id: undefined, values: { item: 'trip', date: '2026-07-02' } },
          ],
        },
      },
      form,
    );
    expect(form.setFieldValue).not.toHaveBeenCalled();
    handlers.change!({ entries: { costs: [undefined, { values: { item: null } }] } }, form);
    expect(form.setFieldValue.mock.calls).toEqual([
      [['entries', 'costs', 1, 'values', 'date'], null],
    ]);
    const query = { pageNum: 1, pageSize: 20, keyword: '  事由 ' };
    expect(createBillListHandlers(definition).beforeQuery(query).keyword).toBe('事由');
    expect(query.keyword).toBe('  事由 ');
  });
});
