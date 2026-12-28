import { describe, it, expect, vi } from 'vitest';
import {
  initialBillValues,
  formValuesFor,
  buildBillCommand,
  displayValue,
  missingSubmitField,
} from './billValues';
import { compareField, fieldState, sumValues } from './fieldRules';
import { createBillFormHandlers } from './useBillFormHandlers';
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
