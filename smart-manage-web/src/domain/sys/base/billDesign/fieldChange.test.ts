import { expect, it } from 'vitest';
import { listSources, listViewOf, withListView } from '../billRuntime/listModel';
import type { BillField } from '../billRuntime/types';
import { changeField } from './fieldChange';
import { canCopyValue, canDefaultFrom, sameKind } from './designOptions';
import { previewError } from './transfer';
import { edit, openDraft, step } from './history';
import { addListField } from './listDesignModel';
import { newDefinition, place } from './model';
import type { DesignCatalog } from './types';

const catalog: DesignCatalog = { apps: [], plugins: [] };

function sample(type: BillField['type'] = 'TEXT', detail = false) {
  const base = newDefinition('demo.office', 'travel', '出差申请', 't_demo_travel');
  const root = base.layout.children![0]!.id;
  const container = detail
    ? place(base, { kind: 'create', tool: 'EntryTable' }, base.layout.id)
    : { definition: base, selected: root };
  if (typeof container === 'string') throw new Error(container);
  const first = place(container.definition, { kind: 'create', tool: type }, container.selected);
  if (typeof first === 'string') throw new Error(first);
  const second = place(first.definition, { kind: 'create', tool: 'TEXT' }, root);
  if (typeof second === 'string') throw new Error(second);
  const source = second.definition.entities.at(-1)!.fields[0]!;
  const target = second.definition.entities[0]!.fields.at(-1)!;
  const added = addListField(
    listViewOf(second.definition),
    listSources(second.definition).get(source.id)!,
    'table',
  );
  if (typeof added === 'string' || !added.next) throw new Error('无法添加字段');
  const view = added.next;
  const definition = withListView(second.definition, view);
  const change = (patch: Partial<BillField>, plugins = catalog) =>
    changeField(definition, first.selected, patch, plugins);
  return { source, target, definition, view, change };
}

it('字段、输入控件及列表一次更改，保留通用属性，支持整体撤销和重做', () => {
  const { definition, source, target, view, change } = sample();
  source.rules = { readOnly: true, visibleWhen: { fieldId: target.id, operator: 'NOT_EMPTY' } };
  target.rules = { requiredWhen: { fieldId: source.id, operator: 'EMPTY' } };
  const input = definition.layout.children![0]!.children![0]!;
  input.input = { help: '请填写申请人', showCount: true };
  view.common = [source.id];
  const editor = openDraft({ definition });
  const result = change({ type: 'USER' });
  if (typeof result === 'string') throw new Error(result);
  expect(result.reset).toContain('不适用的输入样式');
  expect(result.definition.layout.children![0]!.children![0]!.input).toEqual({
    help: '请填写申请人',
  });
  expect(result.definition.entities[0]!.fields[0]!.rules).toEqual(source.rules);
  expect(result.definition.listView?.common).toEqual([source.id]);
  expect(result.definition.listView?.columns.at(-1)).toMatchObject({
    filterable: false,
    sortable: false,
  });
  expect(view.columns.at(-1)).toMatchObject({ filterable: true, sortable: true });
  const undo = step(edit(editor, result), true);
  expect(undo.definition).toBe(definition);
  expect(step(undo, false).definition).toBe(result.definition);
});

it('快捷搜索、筛选、默认排序和引用属性列不能在类型变化后悬空', () => {
  const { source, view, change } = sample();
  view.quick.push(source.id);
  expect(change({ type: 'USER' })).toContain('快捷搜索');
  view.quick.pop();
  view.fixedFilters.push({ path: source.id, operator: 'EQ', values: ['1'] });
  expect(change({ type: 'USER' })).toContain('固定条件');
  view.defaultFilters = view.fixedFilters;
  view.fixedFilters = [];
  view.common.push(source.id);
  expect(change({ type: 'USER' })).toContain('默认条件');
  view.defaultFilters = [];
  view.sortId = view.columns.at(-1)!.id;
  view.sortOrder = 'ASC';
  expect(change({ type: 'USER' })).toContain('默认排序');
  const ref = sample('USER');
  ref.view.columns.push({ id: 'label', path: ref.source.id + '.name' });
  expect(ref.change({ type: 'TEXT' })).toContain('名称或编码列');
});

it('兼容的数值列汇总和格式继续使用，切换至不适用类型前要求调整', () => {
  const { change, view } = sample('INTEGER', true);
  const column = view.columns.at(-1)!;
  column.format = 'number';
  column.aggregate = 'SUM';
  expect(change({ type: 'DECIMAL' })).toMatchObject({
    definition: { listView: { columns: view.columns } },
  });
  expect(change({ type: 'TEXT' })).toContain('分录取值');
  column.aggregate = 'FIRST';
  expect(change({ type: 'TEXT' })).toContain('显示格式');
});

it('识别其他字段的默认来源、显示条件、分录合计、上下限和任职过滤', () => {
  const { source, target, change } = sample();
  target.rules = { defaultSource: 'FIELD', defaultFieldId: source.id };
  expect(change({ type: 'DATE' })).toContain('默认值');
  target.rules = { visibleWhen: { fieldId: source.id, operator: 'EQ', value: '国内' } };
  expect(change({ type: 'DATE' })).toContain('显示条件');
  const detail = sample('DECIMAL', true);
  detail.target.type = 'DECIMAL';
  detail.target.rules = { sumFieldId: detail.source.id };
  expect(detail.change({ type: 'INTEGER' })).toContain('分录合计');
  const numeric = sample('DECIMAL');
  numeric.target.type = 'DECIMAL';
  numeric.target.rules = { minFieldId: numeric.source.id };
  expect(numeric.change({ type: 'INTEGER' })).toContain('下限');
  const ref = sample('REFERENCE');
  ref.source.target = 'USER';
  ref.target.type = 'ORG';
  ref.target.rules = { filter: { fieldId: ref.source.id, attribute: 'member', operator: 'EQ' } };
  expect(ref.change({ target: 'APP' })).toContain('候选过滤');
  expect(ref.change({ type: 'MULTI_REFERENCE' })).toContain('候选过滤');
});

it('单选切换多选保留枚举项，停用前检查默认值、联动和筛选依赖', () => {
  const { source, target, view, change } = sample('ENUM');
  source.options = [
    { value: 'A', label: '境内' },
    { value: 'B', label: '境外' },
  ];
  const disable = { options: [{ value: 'A', label: '境内', disabled: true }, source.options[1]!] };
  source.rules = { defaultValue: 'A' };
  expect(change(disable)).toContain('默认值');
  source.rules = {};
  target.rules = { readOnlyWhen: { fieldId: source.id, operator: 'NE', value: 'A' } };
  expect(change(disable)).toContain('只读条件');
  target.rules = {};
  view.fixedFilters.push({ path: source.id, operator: 'IN', values: ['A'] });
  expect(change(disable)).toContain('固定条件');
  const result = change({ type: 'MULTI_ENUM' });
  if (typeof result === 'string') throw new Error(result);
  expect(result.reset).toEqual([]);
  expect(result.definition.entities[0]!.fields[0]!.options).toEqual(source.options);
  expect(result.definition.listView?.fixedFilters).toEqual(view.fixedFilters);
});

it('插件按参数声明检查类型与可写性，赋值双方的类型必须相同', () => {
  const { source, target, definition, change } = sample();
  const plugins: DesignCatalog = {
    apps: [],
    plugins: [
      {
        name: '带出字段',
        key: 'copyEmpty',
        events: ['form.init'],
        parameters: [
          { key: 'source', name: '来源', types: ['TEXT', 'USER'] },
          { key: 'target', name: '目标', types: ['TEXT', 'USER'] },
        ],
      },
      {
        name: '校验事由',
        key: 'checkReason',
        events: ['save.validate'],
        parameters: [{ key: 'reason', name: '事由', types: ['TEXT'] }],
      },
    ],
  };
  definition.plugins = [
    {
      id: 'fill',
      key: 'copyEmpty',
      enabled: true,
      event: 'form.init',
      bindings: { source: target.id, target: source.id },
    },
  ];
  expect(change({ type: 'USER' }, plugins)).toContain('带出字段');
  expect(change({ rules: { readOnly: true } }, plugins)).toContain('带出字段');
  definition.plugins = [
    {
      id: 'verify',
      key: 'checkReason',
      enabled: true,
      event: 'save.validate',
      bindings: { reason: source.id },
    },
  ];
  expect(change({ type: 'USER' }, plugins)).toContain('校验事由');
});

it('带出插件按枚举内容与顺序比较选项，忽略导入的 JSON 属性顺序', () => {
  const { source, target } = sample('ENUM');
  source.options = [{ value: 'A', label: '境内' }];
  target.type = 'ENUM';
  target.options = [{ label: '境内', value: 'A', disabled: null }];
  expect(canCopyValue(source, target)).toBe(true);
  target.options[0]!.disabled = true;
  expect(canCopyValue(source, target)).toBe(false);
});

it('同类引用保留分类和过滤，禁止直接更换使用固定 ID 的资料分类', () => {
  const { source, change } = sample('BASIC');
  source.category = 'CITY';
  source.rules = {
    defaultValue: '1201',
    display: 'both',
    filter: { attribute: 'number', operator: 'PREFIX', value: 'CN' },
  };
  const changed = change({ type: 'REFERENCE' });
  if (typeof changed === 'string') throw new Error(changed);
  expect(changed.definition.entities[0]!.fields[0]!).toMatchObject({
    type: 'REFERENCE',
    target: 'BASIC',
    category: 'CITY',
    rules: source.rules,
  });
  expect(change({ category: 'DEPT' })).toContain('候选过滤');
  source.rules.filter = null;
  expect(change({ category: 'DEPT' })).toContain('默认值');
});

it.each(['ENUM', 'MULTI_ENUM'] as const)(
  '%s 同行默认按启用编码子集校验，独立于标题和顺序',
  (type) => {
    const { source, target, definition, change } = sample(type);
    source.options = [
      { value: 'A', label: '境内' },
      { value: 'B', label: '境外' },
      { value: 'C', label: '其他', disabled: true },
    ];
    target.type = type;
    const first = { value: 'B', label: '国际' };
    const second = { value: 'A', label: '国内' };
    target.options = [first, second, { value: 'D', label: '额外项' }];
    target.rules = { defaultSource: 'FIELD', defaultFieldId: source.id, readOnly: true };
    expect(canDefaultFrom(target, source)).toBe(true);
    expect(canDefaultFrom(source, target)).toBe(false);
    expect(sameKind(target, source)).toBe(true);
    expect(previewError(definition, catalog)).toBeUndefined();
    const targetControl = definition.layout.children![0]!.children![1]!.id;
    expect(changeField(definition, targetControl, { options: [first] }, catalog)).toContain(
      '默认来源',
    );
    expect(
      changeField(
        definition,
        targetControl,
        { options: [first, { ...second, disabled: true }] },
        catalog,
      ),
    ).toContain('默认来源');
    expect(
      change({ options: source.options.map((item) => ({ ...item, disabled: false })) }),
    ).toContain('默认值绑定');
    // 已停用的 C 也可能是新编码 C1 的前缀，新增行不等于恢复原行。
    const typing = change({ options: [...source.options, { value: 'C', label: '新选项' }] });
    if (typeof typing === 'string') throw new Error(typing);
    expect(previewError(typing.definition, catalog)).toContain('默认来源');
    target.options = [first, { ...second, disabled: true }];
    expect(canDefaultFrom(target, source)).toBe(false);
    expect(previewError(definition, catalog)).toContain('默认来源');
  },
);
