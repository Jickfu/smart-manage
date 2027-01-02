import { expect, it } from 'vitest';
import { listSources, listViewOf, withListView } from '../billRuntime/listModel';
import { ruleInputs, type BillRule } from '../billRuntime/businessRules';
import { bindRuleExpression, ruleColumns, sourceFields } from './ruleOptions';
import type { BillField } from '../billRuntime/types';
import { changeField } from './fieldChange';
import { canCopyValue, canDefaultFrom, sameKind } from './designOptions';
import { checkBindings, decodePackage, encodePackage, previewError } from './transfer';
import { edit, openDraft, step } from './history';
import { addListField } from './listDesignModel';
import { copyFieldControl, designIndex, newDefinition, place } from './model';
import { checkInstalledReferences } from './referenceModel';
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

it('已保护字段不能切换为合计、只读或隐藏，导入也遵循相同约束', () => {
  const { definition, source, change } = sample('DECIMAL');
  definition.sourceLockedFields = [source.id];
  for (const rules of [{ sumFieldId: 'amount' }, { readOnly: true }, { hidden: true }]) {
    expect(change({ rules })).toContain('下推保护');
  }
  expect(decodePackage(encodePackage(definition))).toEqual(definition);
  source.rules = { readOnly: true };
  expect(decodePackage(encodePackage(definition))).toBeUndefined();
});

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

const project = {
  objectKey: 'demo.office.project',
  version: 1,
  nameFieldId: 'title',
  properties: [
    { id: 'field:budget', name: '预算', type: 'DECIMAL' },
    { id: 'bizDate', name: '业务日期', type: 'DATE' },
  ],
};

it('候选过滤保护其他引用的公开属性，导入校验分组结构和两种过滤的互斥关系', () => {
  const { source, target, definition, change } = sample('REFERENCE');
  source.target = 'BILL';
  source.objectRef = project;
  target.type = 'REFERENCE';
  target.target = 'BILL';
  target.objectRef = project;
  target.rules = {
    selection: {
      base: {
        match: 'ANY',
        conditions: [],
        groups: [
          {
            match: 'ALL',
            conditions: [
              {
                attribute: 'field:budget',
                operator: 'GE',
                fieldId: source.id,
                property: 'field:budget',
              },
            ],
          },
        ],
      },
    },
  };
  expect(checkBindings(definition, catalog)).toBeUndefined();
  expect(change({ objectRef: { ...project, properties: [] } })).toContain('候选过滤');
  const text = encodePackage(definition);
  expect(JSON.parse(text).schemaVersion).toBe(8);
  expect(decodePackage(text)).toEqual(definition);
  const rules = target.rules;
  rules.selectionInputs = {};
  expect(decodePackage(encodePackage(definition))).toBeUndefined();
  delete rules.selectionInputs;
  rules.selectionForList = true;
  expect(decodePackage(encodePackage(definition))).toBeUndefined();
  delete rules.selectionForList;
  rules.filter = { attribute: 'number', operator: 'EQ', value: '001' };
  expect(decodePackage(encodePackage(definition))).toBeUndefined();
  delete rules.filter;
  rules.selection!.applyToList = true;
  expect(checkBindings(definition, catalog)).toContain('常用条件或方案查询');
  definition.listView!.advanced.push(source.id);
  expect(checkBindings(definition, catalog)).toBeUndefined();
  delete rules.selection!.applyToList;
  rules.selection!.base!.groups![0]!.conditions = [];
  expect(decodePackage(encodePackage(definition))).toBeUndefined();
});

it('明细候选可读单头，不允许单头引用某行，也不能固定引用标识或和其他对象比较', () => {
  const { source, target, definition } = sample('REFERENCE', true);
  source.target = 'BILL';
  source.objectRef = project;
  target.type = 'REFERENCE';
  target.target = 'BILL';
  target.objectRef = project;
  source.rules = {
    selection: {
      base: { match: 'ALL', conditions: [{ attribute: 'id', operator: 'EQ', fieldId: target.id }] },
    },
  };
  expect(checkBindings(definition, catalog)).toBeUndefined();
  target.objectRef = { ...project, objectKey: 'demo.office.lease' };
  expect(checkBindings(definition, catalog)).toContain('类型匹配');
  source.rules.selection!.base!.conditions = [{ attribute: 'id', operator: 'EQ', value: '9' }];
  expect(checkBindings(definition, catalog)).toContain('不能固定');
  source.rules = undefined;
  target.rules = {
    selection: {
      base: {
        match: 'ALL',
        conditions: [
          { attribute: 'number', operator: 'EQ', fieldId: source.id, property: 'number' },
        ],
      },
    },
  };
  expect(checkBindings(definition, catalog)).toContain('单头或同行');
});

it('规则的判断和各个取值分支保护引用属性，允许同类型改名、解除后移除和修复旧稿', () => {
  const { source, target, definition, change } = sample('REFERENCE');
  source.target = 'BILL';
  source.objectRef = project;
  target.type = 'DECIMAL';
  const property = { fieldId: source.id, property: 'field:budget' };
  const conditional: BillRule = {
    id: 'limit',
    name: '预算控制',
    enabled: false,
    targetId: target.id,
    action: 'CHECK',
    match: 'ALL',
    stage: 'SAVE',
    message: '请核对预算',
    conditions: [{ ...property, operator: 'GT', otherId: target.id }],
  };
  definition.rules = [conditional];
  expect(ruleInputs(conditional)).toEqual(new Set([source.id, target.id]));
  const remove = { objectRef: { ...project, properties: [] } };
  expect(change(remove)).toContain('预算控制');
  const revised = (type: string) => ({
    objectRef: {
      ...project,
      version: 2,
      properties: [{ id: property.property, name: '项目预算', type }],
    },
  });
  expect(change(revised('TEXT'))).toContain('预算控制');
  expect(change(revised('DECIMAL'))).toHaveProperty('definition');

  const expression = { kind: 'FIELD' as const, ...property };
  const calculation: BillRule = {
    id: 'budget',
    name: '预算带入',
    enabled: true,
    targetId: target.id,
    action: 'ASSIGN',
    match: 'ALL',
    conditions: [{ fieldId: source.id, operator: 'EMPTY' }],
    whenTrue: { kind: 'LITERAL', literal: '0' },
    whenFalse: { kind: 'FUNCTION', key: 'abs', arguments: [expression] },
  };
  definition.rules = [calculation];
  expect(change(remove)).toContain('预算带入');
  calculation.whenTrue = expression;
  calculation.whenFalse = { kind: 'LITERAL', literal: null };
  expect(change(remove)).toContain('预算带入');
  source.objectRef = remove.objectRef;
  expect(checkBindings(definition, catalog)).toContain('预算带入');
  expect(change({ objectRef: project })).toHaveProperty('definition');
  definition.rules = [];
  source.objectRef = project;
  expect(change(remove)).toHaveProperty('definition');
});

it('业务规则按实体路径查找引用属性，结构化结果仍保存稳定的属性标识', () => {
  const { source, target, definition } = sample('REFERENCE');
  source.target = 'BILL';
  source.key = 'project';
  source.objectRef = project;
  target.type = 'DECIMAL';
  const columns = ruleColumns(definition.entities);
  const path = "head.project.field('budget')";
  expect(sourceFields(columns).find((item) => item.path === path)?.field.name).toBe('预算');
  expect(bindRuleExpression(path, columns, columns[1]!, []).value).toEqual({
    kind: 'FIELD',
    fieldId: source.id,
    property: 'field:budget',
  });
  expect(
    bindRuleExpression("head.project.field('missing')", columns, columns[1]!, []).error,
  ).toContain('有效');
});

it('带连字符的属性可作为减法函数参数，方案存取保留原标识，禁止未加引号或拼接的属性路径', () => {
  const { source, target, definition } = sample('REFERENCE');
  source.target = 'BILL';
  source.key = 'project';
  source.objectRef = {
    ...project,
    properties: [
      { id: 'field:budget-limit', name: '预算', type: 'DECIMAL' },
      { id: 'field:budget_limit', name: '备用预算', type: 'DECIMAL' },
    ],
  };
  target.type = 'DECIMAL';
  const columns = ruleColumns(definition.entities);
  const bind = (text: string) =>
    bindRuleExpression(text, columns, columns[1]!, [
      {
        key: 'subtract.v1',
        name: '相减',
        kind: 'BUILTIN',
        group: '数值',
        parameters: [
          { key: 'left', name: '被减数', type: 'DECIMAL' },
          { key: 'right', name: '减数', type: 'DECIMAL' },
        ],
        returnType: 'DECIMAL',
      },
    ]);
  expect(bind('head.project.field.budget-limit').error).toContain('无效');
  expect(bind('head.project.field(budget_limit)').error).toContain('单引号');
  expect(bind("head.project.field('budget-limit', 'budget_limit')").error).toContain('单引号');
  const { value } = bind("subtract.v1(head.project.field( 'budget-limit' ), -2)");
  expect(value?.arguments).toEqual([
    { kind: 'FIELD', fieldId: source.id, property: 'field:budget-limit' },
    { kind: 'LITERAL', literal: '-2' },
  ]);
  definition.rules = [
    {
      id: 'budget',
      name: '核算预算',
      enabled: true,
      targetId: target.id,
      action: 'ASSIGN',
      match: 'ALL',
      conditions: [{ fieldId: source.id, operator: 'NOT_EMPTY' }],
      whenTrue: value,
    },
  ];
  expect(decodePackage(encodePackage(definition))).toEqual(definition);
});

it('引用属性由候选过滤、列表或取值规则使用时，禁止产生悬空路径', () => {
  const { source, target, definition, view, change } = sample('REFERENCE');
  source.target = 'BILL';
  source.objectRef = project;
  const remove = { objectRef: { ...project, properties: [] } };
  source.rules = { filter: { attribute: 'bizDate', operator: 'EQ', value: '2026-12-27' } };
  expect(change(remove)).toContain('候选过滤');
  source.rules = {};
  target.rules = {
    defaultSource: 'REFERENCE',
    defaultFieldId: source.id,
    referenceProperty: 'field:budget',
  };
  expect(change(remove)).toContain('引用属性取值');
  expect(change({ type: 'MULTI_REFERENCE' })).toContain('引用属性取值');
  expect(change({ objectRef: { ...project, version: 2 } })).toHaveProperty('definition');
  expect(
    change({ rules: { filter: { attribute: 'id', operator: 'EQ', fieldId: target.id } } }),
  ).toContain('循环');
  target.rules = {};
  view.columns.push({ id: 'amount', path: source.id + '.field:budget' });
  expect(change(remove)).toContain('引用属性的列');
  expect(decodePackage(encodePackage(definition))).toEqual(definition);
  view.columns.pop();
  const replaced = change({ target: 'ORG' });
  if (typeof replaced === 'string') throw new Error(replaced);
  expect(designIndex(replaced.definition).fields.get(source.id)?.objectRef).toBeUndefined();
  expect(checkInstalledReferences(replaced.definition, definition)).toContain('不能更换');
  const upgraded = structuredClone(definition);
  designIndex(upgraded).fields.get(source.id)!.objectRef = { ...project, version: 2 };
  expect(checkInstalledReferences(upgraded, definition)).toBeUndefined();
  expect(
    sameKind(source, { ...source, objectRef: { ...project, objectKey: 'demo.office.cost' } }),
  ).toBe(false);
});

it('停用分支不阻止列表同步，启用后同行依赖不能从分行匹配的列表推断', () => {
  const { source, definition } = sample('REFERENCE', true);
  source.target = 'BILL';
  source.objectRef = project;
  const cost = { id: 'cost', key: 'cost', name: '费用', type: 'DECIMAL' as const };
  definition.entities[1]!.fields.push(cost);
  const branch = {
    name: '费用限制',
    enabled: false,
    when: {
      match: 'ALL' as const,
      conditions: [{ attribute: cost.id, operator: 'NOT_EMPTY' as const }],
    },
    thenGroup: {
      match: 'ALL' as const,
      conditions: [{ attribute: 'field:budget', operator: 'GE' as const, fieldId: cost.id }],
    },
  };
  source.rules = { selection: { branches: [branch], applyToList: true } };
  expect(checkBindings(definition, catalog)).toBeUndefined();
  branch.enabled = true;
  expect(checkBindings(definition, catalog)).toContain('费用');
  definition.listView!.common.push(cost.id);
  definition.listView!.separateRows = true;
  expect(checkBindings(definition, catalog)).toContain('分行');
  definition.listView!.detailId = definition.entities[1]!.id;
  expect(checkBindings(definition, catalog)).toBeUndefined();
});

it('带入仅使用单头或同行的单选引用，属性类型匹配，兼容系统引用并避免间接循环', () => {
  const { source, target, definition } = sample('REFERENCE');
  source.target = 'BILL';
  source.objectRef = project;
  target.type = 'DATE';
  target.rules = {
    defaultSource: 'REFERENCE',
    defaultFieldId: source.id,
    referenceProperty: 'bizDate',
  };
  expect(previewError(definition, catalog)).toBeUndefined();
  target.rules.referenceProperty = 'field:budget';
  expect(checkBindings(definition, catalog)).toContain('类型匹配');
  target.type = 'TEXT';
  expect(checkBindings(definition, catalog)).toBeUndefined();
  target.rules.readOnly = true;
  expect(checkBindings(definition, catalog)).toContain('引用属性');
  target.rules.readOnly = false;
  target.rules.referenceProperty = 'number';
  source.target = 'USER';
  delete source.objectRef;
  expect(checkBindings(definition, catalog)).toBeUndefined();
  definition.entities[0]!.fields.push({
    ...target,
    id: 'alias',
    rules: { defaultSource: 'FIELD', defaultFieldId: target.id },
  });
  source.rules = { filter: { attribute: 'name', operator: 'EQ', fieldId: 'alias' } };
  expect(checkBindings(definition, catalog)).toContain('循环');
  const separated = sample('USER', true);
  separated.target.rules = { ...target.rules, defaultFieldId: separated.source.id };
  expect(checkBindings(separated.definition, catalog)).toContain('同一实体');
});

it('复制字段保留对象契约，清除引用取值，方案包拒绝重复和非法属性路径', () => {
  const { source, target, definition } = sample('REFERENCE');
  source.target = 'BILL';
  source.objectRef = project;
  target.rules = {
    defaultSource: 'REFERENCE',
    defaultFieldId: source.id,
    referenceProperty: 'field:budget',
  };
  function copy(id: string) {
    const result = copyFieldControl(definition, designIndex(definition).bindings.get(id)!.id);
    if (typeof result === 'string') throw new Error(result);
    const index = designIndex(result.definition);
    return index.fields.get(index.controls.get(result.selected)!.fieldId!)!;
  }
  const cloned = copy(source.id);
  expect(cloned.objectRef).toEqual(project);
  expect(cloned.objectRef).not.toBe(project);
  expect(copy(target.id).rules).toEqual({});
  expect(decodePackage(encodePackage(definition))).toEqual(definition);
  source.objectRef = { ...project, properties: [...project.properties, project.properties[0]!] };
  expect(decodePackage(encodePackage(definition))).toBeUndefined();
  source.objectRef.properties = [{ id: 'field:entry.price', name: '分录', type: 'TEXT' }];
  expect(decodePackage(encodePackage(definition))).toBeUndefined();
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
