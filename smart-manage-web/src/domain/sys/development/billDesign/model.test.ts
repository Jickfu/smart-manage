import { designDiff, templatePathTitle } from './designDiff';
import { arrangeLayout, canArrange, layoutTargets, unwrapLayout } from './arrangeLayout';
import { describe, it, expect } from 'vitest';
import {
  acceptsTool,
  batchFieldStyle,
  copyFieldControl,
  deleteUnbound,
  designIndex,
  newDefinition,
  place,
  removeControl,
  type Change,
  type Placement,
} from './model';
import type { BillDefinition } from '../billRuntime/types';
import { dirty, edit, openDraft, step, savedEditor } from './history';
import { decodePackage, encodePackage, previewError, readableDefinition } from './transfer';
import { checkCommands, matchesInput, serviceInputs } from './commands';
import type { DesignCatalog } from './types';

function travel() {
  return newDefinition('demo.office', 'travel', '出差申请', 't_demo_travel');
}
function add(definition: BillDefinition, action: Placement, ancestor?: string): Change {
  const dataTarget =
    action.kind === 'create'
      ? !['Flex', 'FieldPanel', 'Card', 'EntryTable'].includes(action.tool)
      : action.kind === 'bind' && designIndex(definition).fields.has(action.id);
  const target =
    ancestor ?? (dataTarget ? definition.layout.children![0]!.id : definition.layout.id);
  const changed = place(definition, action, target);
  if (typeof changed === 'string') throw new Error(changed);
  return changed;
}
const text = { kind: 'create', tool: 'TEXT' } as const;

describe('组合与调整布局', () => {
  it('拆分保留字段身份与原顺序，整组移动只产生一次撤销', () => {
    const first = add(travel(), text);
    expect(canArrange(designIndex(first.definition), first.selected)).toBe(false);
    const second = add(first.definition, text);
    const third = add(second.definition, text);
    const definition = third.definition;
    const panel = definition.layout.children![0]!;
    panel.maxColumns = 3;
    panel.children![0]!.fullWidth = true;
    const split = arrangeLayout(definition, third.selected, {
      kind: 'FieldPanel',
      ids: [third.selected, first.selected],
      title: '补充信息',
    });
    if (typeof split === 'string') throw new Error(split);
    expect(split.definition.entities).toEqual(definition.entities);
    expect(split.definition.layout.children).toMatchObject([
      { id: panel.id, children: [{ id: second.selected }] },
      {
        id: split.selected,
        title: '补充信息',
        maxColumns: 3,
        children: [{ id: first.selected, fullWidth: true }, { id: third.selected }],
      },
    ]);
    expect(panel.children).toHaveLength(3);
    expect(decodePackage(encodePackage(split.definition))).toEqual(split.definition);
    const moved = arrangeLayout(split.definition, first.selected, {
      kind: 'move',
      target: panel.id,
      ids: [third.selected, first.selected],
    });
    if (typeof moved === 'string') throw new Error(moved);
    expect(moved.definition.layout.children![0]!.children!.map((item) => item.id)).toEqual([
      second.selected,
      first.selected,
      third.selected,
    ]);
    const editor = edit(openDraft({ definition: split.definition }), moved);
    expect(step(editor, true).definition).toEqual(split.definition);
    expect(step(step(editor, true), false).definition).toEqual(moved.definition);
  });

  it('卡片、Flex 组合和解除保留表格，排除移动到自身、子树或其他实体', () => {
    const original = add(travel(), { kind: 'create', tool: 'EntryTable' });
    const row = add(original.definition, text, original.selected);
    const [panel, table] = row.definition.layout.children!;
    const ids = [table!.id, panel!.id];
    const card = arrangeLayout(row.definition, panel!.id, { kind: 'Card', ids, title: '申请' });
    if (typeof card === 'string') throw new Error(card);
    expect(card.definition.layout.children).toMatchObject([
      { type: 'Card', collapsible: true, children: [panel, table] },
    ]);
    expect(unwrapLayout(card.definition, card.selected)?.definition).toEqual(row.definition);
    const flex = arrangeLayout(card.definition, panel!.id, { kind: 'Flex', ids, direction: 'row' });
    if (typeof flex === 'string') throw new Error(flex);
    const index = designIndex(flex.definition);
    expect(
      layoutTargets(flex.definition.layout, index, index.controls.get(card.selected)!, [
        flex.selected,
      ]).map((item) => item.value),
    ).toEqual([flex.definition.layout.id]);
    expect(canArrange(index, row.selected)).toBe(false);
    expect(unwrapLayout(flex.definition, table!.id)).toBeUndefined();
    expect(
      arrangeLayout(flex.definition, flex.selected, {
        kind: 'move',
        ids: [flex.selected],
        target: panel!.id,
      }),
    ).toContain('目标容器');
    expect(arrangeLayout(flex.definition, panel!.id, { kind: 'Card', ids })).toContain('不支持');
    expect(
      arrangeLayout(flex.definition, panel!.id, {
        kind: 'move',
        ids: [panel!.id, row.selected],
        target: flex.definition.layout.id,
      }),
    ).toContain('同一容器');
  });

  it('组合超过嵌套深度时整组拒绝，原容器保持不变', () => {
    const field = add(travel(), text);
    let model = field.definition;
    let child = model.layout.children![0]!.id;
    for (let count = 0; count < 9; count++) {
      const result = arrangeLayout(model, child, { kind: 'Flex', ids: [child] });
      if (typeof result === 'string') throw new Error(result);
      model = result.definition;
      child = result.selected;
    }
    expect(arrangeLayout(model, child, { kind: 'Flex', ids: [child] })).toContain('12 层');
    expect(readableDefinition(model)).toBe(true);
  });
});
const entry = { kind: 'create', tool: 'EntryTable' } as const;
const panel = { kind: 'create', tool: 'FieldPanel' } as const;
const catalog = { apps: [], plugins: [] };

describe('单据设计器命令', () => {
  it('操作服务可选择单选资料的基础属性，拒绝失效属性、跨实体输出和未使用的服务结果', () => {
    const model = travel();
    const head = model.entities[0]!;
    head.fields.push(
      { id: 'reason', key: 'reason', name: '事由', type: 'TEXT' },
      { id: 'owner', key: 'owner', name: '经办人', type: 'USER' },
      { id: 'remark', key: 'remark', name: '备注', type: 'TEXT' },
      { id: 'users', key: 'users', name: '相关人员', type: 'MULTI_REFERENCE', target: 'USER' },
    );
    const services: DesignCatalog = {
      ...catalog,
      commands: [
        {
          key: 'normalizeText.v1',
          name: '整理',
          parameters: [{ key: 'text', name: '文本', types: ['TEXT'] }],
          events: ['command.execute'],
          writable: ['text'],
        },
        {
          key: 'assignText.v1',
          name: '赋值',
          parameters: [{ key: 'value', name: '取值', types: ['TEXT'] }],
          events: ['command.service'],
          writable: ['value'],
        },
      ],
    };
    model.commands = [
      {
        id: 'trim',
        name: '整理',
        enabled: true,
        operation: 'custom',
        positions: ['list'],
        handler: 'normalizeText.v1',
        bindings: { text: 'reason' },
        steps: [
          {
            id: 'read',
            entityId: head.id,
            handler: 'assignText.v1',
            inputs: { value: { kind: 'FIELD', source: 'owner', property: 'name' } },
            outputs: {},
          },
          {
            id: 'write',
            entityId: head.id,
            handler: 'assignText.v1',
            inputs: { value: { kind: 'OUTPUT', source: 'read.value' } },
            outputs: { value: 'remark' },
          },
        ],
      },
    ];
    const command = model.commands[0]!;
    const [read, write] = command.steps!;
    const options = serviceInputs(model, command, services, read!, 0, 'TEXT').map(
      (item) => item.input,
    );
    expect(options.filter((item) => item.source === 'owner').map((item) => item.property)).toEqual([
      'id',
      'number',
      'name',
    ]);
    expect(options.some((item) => item.source === 'users')).toBe(false);
    expect(
      matchesInput(
        { kind: 'CONTEXT', source: 'userId' },
        JSON.parse('{"kind":"CONTEXT","source":"userId","property":null}'),
      ),
    ).toBe(true);
    expect(checkCommands(model, services)).toBeUndefined();
    read!.inputs.value!.property = 'missing';
    expect(checkCommands(model, services)).toContain('来源类型或执行范围');
    read!.inputs.value!.property = 'number';
    model.entities.push({
      id: 'items',
      key: 'items',
      name: '明细',
      fields: [{ id: 'note', key: 'note', name: '明细说明', type: 'TEXT' }],
    });
    write!.entityId = 'items';
    write!.outputs.value = 'note';
    expect(checkCommands(model, services)).toContain('同一实体');
    write!.entityId = head.id;
    write!.outputs.value = 'owner';
    expect(checkCommands(model, services)).toContain('输出字段');
    write!.outputs.value = 'remark';
    write!.inputs.value = { kind: 'CONTEXT', source: 'userId' };
    expect(checkCommands(model, services)).toContain('后续步骤');
  });

  it('新增可空字段的回填在修改标题后仍保留，删除字段与撤销同步更新声明', () => {
    const installed = travel();
    const { definition, selected } = add(installed, text);
    const fieldId = definition.entities[0]!.fields[0]!.id;
    const fills = [{ fieldId, mode: 'FIXED' as const, value: '北京' }];
    const initial = openDraft({ definition, installed, version: 3, publishedVersion: 2, fills });
    const renamed = edit(initial, { definition: { ...definition, name: '差旅申请' }, selected });
    expect(renamed.fills).toEqual(fills);
    const removed = edit(renamed, { definition: installed, selected: installed.layout.id });
    expect(removed.fills).toEqual([]);
    expect(step(removed, true).fills).toEqual(fills);
  });

  it('新增字段改为其他资料分类或多选资料后，原编码不再参与回填且可撤销', () => {
    const installed = travel();
    const { definition, selected } = add(installed, text);
    const field = definition.entities[0]!.fields[0]!;
    Object.assign(field, { type: 'BASIC', category: 'travel_type' });
    const fills = [{ fieldId: field.id, mode: 'CODE' as const, value: 'A' }];
    const initial = openDraft({ definition, installed, version: 3, publishedVersion: 2, fills });
    for (const patch of [
      { category: 'expense_type' },
      { type: 'MULTI_REFERENCE', target: 'BASIC' },
    ]) {
      const next = structuredClone(definition);
      Object.assign(next.entities[0]!.fields[0]!, patch);
      const changed = edit(initial, { definition: next, selected });
      expect(changed.fills).toEqual([]);
      expect(step(changed, true).fills).toEqual(fills);
    }
  });

  it('停用标准按钮恢复默认入口，停用操作则不生成对应入口，自定义编码不占用退出', () => {
    const model = travel();
    model.operations.push('submit');
    model.commands = [
      { id: 'draft', name: '另存申请', operation: 'save', enabled: false, positions: ['edit'] },
      { id: 'send', name: '发起审批', operation: 'submit', enabled: false, positions: ['edit'] },
      { id: 'exit', name: '整理文本', operation: 'custom', enabled: true, positions: ['edit'] },
    ];
    const labels = () => Array.from(designIndex(model).toolbar.values(), (item) => item.name);
    expect(labels()).toEqual(['保存', '提交', '整理文本', '退出']);
    model.operations = ['save'];
    model.commands = model.commands.filter((item) => item.operation !== 'submit');
    expect(labels()).toEqual(['保存', '整理文本', '退出']);
  });

  it('格式 11 保留操作服务顺序和反馈，拒绝无效参数与标准命令附加服务', () => {
    const model = add(travel(), text).definition;
    const head = model.entities[0]!;
    model.commands = [
      {
        id: 'trim',
        enabled: true,
        name: '整理',
        operation: 'custom',
        positions: ['list'],
        handler: 'normalizeText.v1',
        bindings: { text: head.fields[0]!.id },
        batchMode: 'EACH',
        notifyAfterCommit: true,
        steps: [
          {
            id: 'prepare',
            handler: 'assignText.v1',
            entityId: head.id,
            inputs: { value: { kind: 'CONTEXT', source: 'userId' } },
            outputs: {},
          },
        ],
      },
    ];
    const file = encodePackage(model);
    expect(JSON.parse(file).schemaVersion).toBe(11);
    expect(decodePackage(file)).toEqual(model);
    expect(decodePackage(file.replace('CONTEXT', 'SCRIPT'))).toBeUndefined();
    expect(decodePackage(file.replace('CONTEXT', 'LITERAL'))).toBeUndefined();
    model.commands = [
      {
        id: 'remove',
        name: '删除',
        enabled: true,
        operation: 'delete',
        positions: ['list'],
        notifyAfterCommit: true,
      },
    ];
    expect(decodePackage(encodePackage(model))).toBeUndefined();
  });

  it('操作和控件事件要求新格式，拒绝不支持的位置或参数类型', () => {
    const model = add(travel(), text).definition;
    const field = model.entities[0]!.fields[0]!;
    model.commands = [
      {
        id: 'trim',
        enabled: true,
        name: '整理',
        operation: 'custom',
        positions: ['edit'],
        handler: 'normalizeText.v1',
        bindings: { text: field.id },
      },
    ];
    const file = encodePackage(model);
    expect(JSON.parse(file).schemaVersion).toBe(6);
    expect(decodePackage(file)).toEqual(model);
    expect(decodePackage(file.replace('normalizeText.v1', ''))).toBeUndefined();
    expect(decodePackage(file.replace('"edit"', '"other"'))).toBeUndefined();
    expect(previewError(model, catalog)).toContain('未部署');
    delete model.commands;
    model.plugins = [
      {
        id: 'trigger',
        key: 'requireFormValue',
        enabled: true,
        bindings: { source: field.id },
        event: 'form.beforeOperation',
      },
    ];
    expect(JSON.parse(encodePackage(model)).schemaVersion).toBe(6);
  });
  it('业务设置单独标记格式号，跨版本往返保留来源字段保护并拒绝无效引用', () => {
    const base = add(travel(), text).definition;
    const field = base.entities[0]!.fields[0]!;
    const model: BillDefinition = {
      ...base,
      sourceLockedFields: [field.id],
      numbering: { source: 'LOCAL' },
      dataPolicy: { actions: ['read'] },
      attachments: {
        title: '审批材料',
        collapsed: false,
        requiredOnSubmit: false,
        showUploader: true,
        showTime: true,
        allowRemark: true,
      },
    };
    const file = encodePackage(model);
    expect(JSON.parse(file).schemaVersion).toBe(4);
    expect(decodePackage(file)).toEqual(model);
    expect(decodePackage(JSON.stringify({ schemaVersion: 2, definition: model }))).toBeUndefined();
    expect(readableDefinition({ ...model, sourceLockedFields: ['missing'] })).toBe(false);
    expect(
      readableDefinition({ ...model, attachments: { ...model.attachments, maxCount: 0 } }),
    ).toBe(false);
    expect(
      readableDefinition({ ...model, dataPolicy: { actions: ['read'], selfField: field.id } }),
    ).toBe(false);
    expect(readableDefinition({ ...model, numbering: { source: 'MANAGED', segments: [] } })).toBe(
      false,
    );
    expect(designDiff(base, model).length).toBeGreaterThan(0);
  });

  it('审批为可选提交能力，导入校验与单据差异均识别开关', () => {
    const base = travel();
    expect(base.workflowEnabled).toBe(false);
    const enabled = { ...base, operations: ['save', 'submit'], workflowEnabled: true };
    expect(decodePackage(encodePackage(enabled))).toEqual(enabled);
    expect(readableDefinition({ ...enabled, operations: ['save'] })).toBe(false);
    expect(readableDefinition({ ...enabled, workflowEnabled: 'true' })).toBe(false);
    expect(designDiff(base, enabled)).toContainEqual(
      expect.objectContaining({ property: '提交时发起审批', before: '否', after: '是' }),
    );
    expect(designDiff(base, { ...base, workflowEnabled: undefined })).toEqual([]);
  });
  it('拖动字段、撤销和重做保留绑定、标识及已保存版本', () => {
    const first = add(travel(), text);
    const next = add(first.definition, panel);
    const saved = openDraft({ version: 0, definition: next.definition });
    const moved = place(saved.definition, { kind: 'move', id: first.selected }, next.selected);
    if (typeof moved === 'string') throw new Error(moved);
    const updated = edit(saved, moved);
    const after = designIndex(updated.definition);
    expect(after.parents.get(first.selected)?.id).toBe(next.selected);
    expect(updated.definition.entities).toEqual(saved.definition.entities);
    expect(dirty(updated)).toBe(true);
    const previous = step(updated, true);
    expect(previous.definition).toEqual(saved.definition);
    expect(dirty(previous)).toBe(false);
    expect(step(previous, false)).toEqual(updated);
    expect(updated.version).toBe(0);
  });

  it('分录使用独立实体，单头与不同分录的字段不能互换，容器不能循环嵌套', () => {
    const head = add(travel(), text);
    const grid = add(head.definition, entry);
    const field = add(grid.definition, { kind: 'create', tool: 'DECIMAL' }, grid.selected);
    const second = add(field.definition, entry);
    const model = second.definition;
    expect(model.entities[1]?.fields[0]).toMatchObject({
      type: 'DECIMAL',
      precision: 16,
      scale: 2,
    });
    expect(model.listFields).toHaveLength(0);
    expect(place(model, { kind: 'move', id: head.selected }, grid.selected)).toContain('所属实体');
    expect(place(model, { kind: 'move', id: field.selected }, second.selected)).toContain(
      '所属实体',
    );
    expect(
      place(model, { kind: 'move', id: field.selected }, model.layout.children![0]!.id),
    ).toContain('所属实体');
    const flex = add(model, { kind: 'create', tool: 'Flex' });
    const inner = add(flex.definition, { kind: 'create', tool: 'Flex' }, flex.selected);
    expect(place(inner.definition, { kind: 'move', id: flex.selected }, inner.selected)).toContain(
      '子项',
    );
    expect(previewError(model, catalog)).toContain('明细2');
  });

  it('只允许当前容器直接添加合法字段，移动时计算整棵子树深度', () => {
    const flex = { kind: 'create', tool: 'Flex' } as const;
    const row = add(travel(), flex);
    const group = add(row.definition, panel, row.selected);
    expect(place(group.definition, text, row.selected)).toContain('字段布局面板');
    const field = add(group.definition, text, group.selected);
    expect(place(field.definition, text, field.selected)).toContain('字段布局面板');
    expect(designIndex(field.definition).parents.get(field.selected)?.id).toBe(group.selected);
    let parent = add(field.definition, flex);
    for (let level = 2; level < 11; level++) parent = add(parent.definition, flex, parent.selected);
    expect(
      place(parent.definition, { kind: 'move', id: group.selected }, parent.selected),
    ).toContain('12 层');
    expect(place(parent.definition, flex, parent.selected)).toMatchObject({
      definition: expect.anything(),
    });
  });

  it('移除布局不删数据，支持重新绑定，删除实体字段前拦截插件依赖', () => {
    const model = add(travel(), text);
    const field = model.definition.entities[0]!.fields[0]!;
    const removed = removeControl(model.definition, model.selected)!;
    expect(removed.definition.entities[0]!.fields[0]).toEqual(field);
    expect(previewError(removed.definition, catalog)).toContain('放入布局');
    const rebound = add(removed.definition, { kind: 'bind', id: field.id });
    expect(rebound.selected).not.toEqual(model.selected);
    expect(designIndex(rebound.definition).bindings.get(field.id)?.id).toBe(rebound.selected);
    expect(previewError(rebound.definition, catalog)).toBeUndefined();
    const ref = {
      id: 'plugin',
      key: 'trimText',
      event: 'save.beforeWrite',
      enabled: true,
      bindings: { text: field.id },
    };
    expect(deleteUnbound({ ...removed.definition, plugins: [ref] }, field.id)).toContain('插件');
    expect(deleteUnbound(removed.definition, field.id)).toMatchObject({
      definition: { listFields: [] },
    });
  });

  it('同一容器前后移动使用移除后的序号，分录重绑恢复字段', () => {
    const first = add(travel(), text);
    const second = add(first.definition, { kind: 'create', tool: 'Multiline' });
    const moved = place(
      second.definition,
      { kind: 'move', id: first.selected },
      second.selected,
      'after',
    );
    if (typeof moved === 'string') throw new Error(moved);
    expect(moved.definition.layout.children![0]!.children!.map((child) => child.id)).toEqual([
      second.selected,
      first.selected,
    ]);
    const grid = add(moved.definition, entry);
    const row = add(grid.definition, text, grid.selected);
    const unbound = removeControl(row.definition, grid.selected)!;
    const restored = add(unbound.definition, { kind: 'bind', id: row.definition.entities[1]!.id });
    expect(restored.definition.entities).toEqual(row.definition.entities);
    expect(previewError(restored.definition, catalog)).toBeUndefined();
  });
});

describe('控件、字段和保护', () => {
  it('复制控件生成独立标识和列名，保留输入参数，不继承取值、发布锁或插件', () => {
    const first = add(travel(), { kind: 'create', tool: 'MULTI_ENUM' });
    const { definition } = add(first.definition, text);
    const field = definition.entities[0]!.fields[0]!;
    field.column = 'multi_enum2';
    field.options = [{ label: '陆运', value: 'road' }];
    field.rules = { defaultSource: 'FIXED', defaultValue: ['road'], minCount: 1 };
    const node = designIndex(definition).controls.get(first.selected)!;
    node.input = { help: '选择出行方式' };
    node.bold = true;
    definition.plugins.push({
      id: 'trigger',
      key: 'plugin',
      enabled: true,
      event: 'form.change',
      triggerId: field.id,
      bindings: { source: field.id },
    });
    const initial = openDraft({
      definition,
      installed: structuredClone(definition),
      version: 3,
      publishedVersion: 1,
    });
    const copy = copyFieldControl(definition, first.selected);
    if (typeof copy === 'string') throw new Error(copy);
    const changed = edit(initial, copy);
    const index = designIndex(changed.definition);
    const control = index.controls.get(copy.selected)!;
    const copied = index.fields.get(control.fieldId!)!;
    expect(control.id).not.toBe(node.id);
    expect(control.fieldId).not.toBe(field.id);
    expect(index.parents.get(control.id)?.children?.[1]).toBe(control);
    expect(control).toMatchObject({ bold: true, input: node.input });
    expect(copied).toMatchObject({
      key: 'multiEnum3',
      column: 'multi_enum3',
      options: field.options,
    });
    expect(copied.rules).toEqual({ minCount: 1 });
    expect(copied.options).not.toBe(field.options);
    expect(changed.definition.plugins).toEqual(definition.plugins);
    expect(designIndex(changed.installed!).fields.has(copied.id)).toBe(false);
    expect(step(changed, true).definition).toEqual(definition);
    expect(step(step(changed, true), false).selected).toBe(control.id);
  });

  it('复制受当前实体和限制约束，拒绝不可编辑的字段与容器', () => {
    const grid = add(travel(), entry);
    const { definition, selected } = add(grid.definition, text, grid.selected);
    expect(copyFieldControl(definition, grid.selected)).toContain('字段控件');
    const copy = copyFieldControl(definition, selected);
    if (typeof copy === 'string') throw new Error(copy);
    expect(copy.definition.entities[0]?.fields).toEqual([]);
    expect(copy.definition.entities[1]?.fields).toHaveLength(2);
    const rows = definition.entities[1]!.fields;
    rows[0]!.rules = { readOnly: true, defaultValue: '固定值' };
    expect(copyFieldControl(definition, selected)).toContain('只读');
    rows[0]!.rules = undefined;
    for (let serial = 1; serial < 100; serial++)
      rows.push({
        ...rows[0]!,
        id: 'other' + serial,
        key: 'field' + serial,
        column: 'field' + serial,
      });
    expect(copyFieldControl(definition, selected)).toContain('100');
    expect(rows).toHaveLength(100);
  });

  it('跨单头和分录批量设置只更新所选字段的指定样式，整批一次撤销', () => {
    const head = add(travel(), text);
    const other = add(head.definition, text);
    const grid = add(other.definition, entry);
    const { definition, selected } = add(grid.definition, text, grid.selected);
    const index = designIndex(definition);
    index.controls.get(selected)!.width = 150;
    index.controls.get(head.selected)!.fullWidth = true;
    index.controls.get(head.selected)!.color = '#002233';
    const ids = [head.selected, grid.selected, selected];
    const style = { bold: false, fontSize: 16, valueAlign: 'center' as const, color: undefined };
    const updated = batchFieldStyle(definition, ids, style);
    const controls = designIndex(updated).controls;
    expect(controls.get(selected)).toMatchObject({
      width: 150,
      fontSize: 16,
      valueAlign: 'center',
      bold: false,
    });
    expect(controls.get(head.selected)).toMatchObject({
      fullWidth: true,
      fontSize: 16,
      color: '#002233',
    });
    expect(controls.get(other.selected)).toEqual(index.controls.get(other.selected));
    expect(controls.get(grid.selected)?.fontSize).toBeUndefined();
    expect(batchFieldStyle(updated, ids, style)).toBe(updated);
    const changed = edit(openDraft({ definition, version: 1 }), { selected, definition: updated });
    expect(step(changed, true).definition).toEqual(definition);
  });

  it('卡片只允许根层创建，分录过滤多行文本，复合类型产生合法业务键', () => {
    const initial = travel();
    const card = add(initial, { kind: 'create', tool: 'Card' });
    const index = designIndex(card.definition);
    const node = index.controls.get(card.selected)!;
    expect(acceptsTool(card.definition, node, 'Card')).toBe(false);
    expect(place(card.definition, { kind: 'create', tool: 'Card' }, node.id)).toContain('页面主体');
    const group = add(card.definition, panel, node.id);
    const field = add(
      group.definition,
      { kind: 'create', tool: 'MULTI_REFERENCE' },
      group.selected,
    );
    expect(field.definition.entities[0]!.fields[0]).toMatchObject({
      key: 'multiReference1',
      column: 'multi_reference1',
      name: '多选基础资料1',
    });
    const grid = add(field.definition, entry, node.id);
    expect(place(grid.definition, { kind: 'create', tool: 'Multiline' }, grid.selected)).toContain(
      '多行文本',
    );
    expect(place(grid.definition, { kind: 'move', id: card.selected }, group.selected)).toContain(
      '子项',
    );
    expect(grid.definition.listFields).toEqual([]);
  });

  it('已发布字段、列表及规则依赖不可通过移除画布控件后删除', () => {
    const first = add(travel(), text);
    const second = add(first.definition, text);
    const field = first.definition.entities[0]!.fields[0]!;
    const next = removeControl(second.definition, first.selected)!.definition;
    expect(deleteUnbound(next, field.id, first.definition)).toContain('已发布');
    expect(deleteUnbound({ ...next, listFields: [field.id] }, field.id)).toContain('列表');
    next.entities[0]!.fields[1]!.rules = {
      requiredWhen: { fieldId: field.id, operator: 'NOT_EMPTY' },
    };
    expect(deleteUnbound(next, field.id)).toContain('字段规则');
  });

  it('输入按属性合并，保存之后仍可撤销，发布后禁止撤回旧结构', () => {
    const initial = openDraft({ version: 0, publishedVersion: 0, definition: travel() });
    const change = (name: string) => ({
      selected: initial.selected,
      definition: { ...initial.definition, name },
    });
    const first = edit(initial, change('差'), 'name');
    const second = edit(first, change('差旅'), 'name');
    const saved = savedEditor(second, {
      version: 1,
      publishedVersion: 0,
      definition: second.definition,
    });
    expect(saved.past).toHaveLength(1);
    expect(dirty(saved)).toBe(false);
    const previous = step(saved, true);
    expect(previous.definition.name).toBe('出差申请');
    expect(dirty(previous)).toBe(true);
    expect(dirty(step(previous, false))).toBe(false);
    const published = savedEditor(saved, {
      version: 2,
      publishedVersion: 1,
      definition: saved.definition,
      installed: saved.definition,
    });
    expect(published.past).toHaveLength(0);
    expect(published.installed).toEqual(saved.definition);
  });
});

describe('单据方案包', () => {
  it('单据编码与应用路由、保留名称和数据库标识规则一致', () => {
    for (const code of [
      'home',
      'edit',
      'constructor',
      'prototype',
      'bill__detail',
      'bill_',
      'A1',
      'demo'.repeat(8),
    ]) {
      expect(readableDefinition({ ...travel(), objectKey: 'demo.office.' + code })).toBe(false);
    }
    expect(readableDefinition({ ...travel(), objectKey: 'demo.office.travel_1' })).toBe(true);
  });
  it('设计文件区分面板最大列数和字段跨列数，定位不受支持的占位', () => {
    const model = add(travel(), text).definition;
    const panel = model.layout.children![0]!;
    const control = panel.children![0]!;
    panel.maxColumns = 3;
    for (const span of [2, 3] as const) {
      control.columnSpan = span;
      expect(decodePackage(encodePackage(model))).toEqual(model);
    }
    for (const invalid of [1, 4]) {
      const issues: string[] = [];
      const file = encodePackage(model).replace('"columnSpan": 3', '"columnSpan": ' + invalid);
      expect(decodePackage(file, (message) => issues.push(message))).toBeUndefined();
      expect(issues).toEqual(['布局控件（' + control.id + '）的字段跨列数 columnSpan 只能是 2、3']);
    }
  });
  it('保持实体、列表、操作、布局和插件，拒绝外部异常结构及跨实体绑定', () => {
    const model = add(travel(), text).definition;
    const field = model.entities[0]!.fields[0]!.id;
    model.listFields = [field];
    model.plugins = [
      {
        id: 'trim',
        key: 'trimText',
        event: 'save.beforeWrite',
        enabled: true,
        bindings: { text: field },
      },
    ];
    expect(decodePackage(encodePackage(model))).toEqual(JSON.parse(JSON.stringify(model)));
    expect(decodePackage('not json')).toBeUndefined();
    expect(decodePackage(JSON.stringify({ schemaVersion: 3, definition: model }))).toBeUndefined();
    expect(readableDefinition({ ...model, plugins: [null] })).toBe(false);
    expect(readableDefinition({ ...model, listFields: ['missing'] })).toBe(false);
    expect(
      readableDefinition({ ...model, layout: { ...model.layout, color: 'url(script)' } }),
    ).toBe(false);
    const duplicate = structuredClone(model);
    duplicate.layout.children!.push(duplicate.layout.children![0]!);
    expect(decodePackage(encodePackage(duplicate))).toBeUndefined();
    const wrongOwner = add(model, entry).definition;
    wrongOwner.layout.children![1]!.children = wrongOwner.layout.children![0]!.children;
    wrongOwner.layout.children![0]!.children = [];
    expect(readableDefinition(wrongOwner)).toBe(false);
    const deep = travel();
    for (let level = 0; level < 12; level++)
      deep.layout = { id: 'deep' + level, type: 'Flex', children: [deep.layout] };
    expect(readableDefinition(deep)).toBe(false);
  });
  it.each(['constructor', 'prototype', '__proto__'])('拒绝把保留名 %s 写入表单路径', (key) => {
    const model = add(travel(), text).definition;
    const field = model.entities[0]!.fields[0]!;
    const unsafe = structuredClone(model);
    unsafe.entities[0]!.fields[0]!.key = key;
    expect(decodePackage(encodePackage(unsafe))).toBeUndefined();
    const withDetail = add(model, entry).definition;
    withDetail.entities[1]!.key = key;
    expect(decodePackage(encodePackage(withDetail))).toBeUndefined();
    model.plugins = [
      {
        id: 'trim',
        key: 'trimText',
        event: 'save.beforeWrite',
        enabled: true,
        bindings: { [key]: field.id },
      },
    ];
    expect(decodePackage(encodePackage(model))).toBeUndefined();
  });

  it('计算字段可供插件读取，只有停用计算规则后才允许作为回填目标', () => {
    const model = add(add(travel(), text).definition, text).definition;
    const [source, target] = model.entities[0]!.fields;
    model.rules = [
      {
        id: 'assignment',
        name: '计算摘要',
        targetId: target!.id,
        enabled: true,
        action: 'ASSIGN',
        match: 'ALL',
        conditions: [],
        whenTrue: { kind: 'LITERAL', literal: '草稿' },
      },
    ];
    model.plugins = [
      {
        id: 'carry',
        key: 'copyValue',
        event: 'form.change',
        enabled: true,
        bindings: { source: source!.id, target: target!.id },
      },
    ];
    const withPlugins = {
      apps: [],
      plugins: [
        {
          key: 'copyValue',
          name: '赋值给目标字段',
          events: ['form.change'],
          parameters: [
            { key: 'source', name: '来源字段', types: ['TEXT' as const] },
            { key: 'target', name: '目标字段', types: ['TEXT' as const] },
          ],
        },
      ],
    };
    expect(previewError(model, withPlugins)).toContain('可写入的目标字段');
    model.rules[0]!.enabled = false;
    expect(previewError(model, withPlugins)).toBeUndefined();
    model.rules[0]!.enabled = true;
    model.rules[0]!.targetId = source!.id;
    expect(previewError(model, withPlugins)).toBeUndefined();
  });

  it('预览前核对基础资料分类、插件注册和出入字段类型', () => {
    const first = add(travel(), { kind: 'create', tool: 'BASIC' });
    const model = add(first.definition, text).definition;
    expect(previewError(model, catalog)).toContain('分类');
    const [source, target] = model.entities[0]!.fields;
    source!.category = 'CATEGORY';
    model.plugins = [
      {
        id: 'carry',
        key: 'copyEmpty',
        event: 'form.change',
        enabled: true,
        bindings: { source: source!.id, target: target!.id },
      },
    ];
    expect(previewError(model, catalog)).toContain('不可用');
    const withPlugins = {
      apps: [],
      plugins: [
        {
          key: 'copyEmpty',
          name: '空值时带出字段',
          events: ['form.change'],
          parameters: [
            { key: 'source', name: '来源字段', types: ['BASIC' as const, 'TEXT' as const] },
            { key: 'target', name: '目标字段', types: ['BASIC' as const, 'TEXT' as const] },
          ],
        },
      ],
    };
    expect(previewError(model, withPlugins)).toContain('带出字段');
    target!.type = 'BASIC';
    target!.category = 'CATEGORY';
    expect(previewError(model, withPlugins)).toBeUndefined();
  });
});

it('对照草稿以稳定标识识别改名和顺序变化，不修改两份设计', () => {
  const original = travel();
  const next = structuredClone(original);
  next.name = '新名称';
  next.layout.children!.push({ id: 'cardForTest', type: 'Card', children: [] });
  expect(templatePathTitle(next)('layout.children[cardForTest].@parent')).toBe(
    '界面 / 卡片 / 所属容器',
  );
  expect(designDiff(original, original)).toEqual([]);
  const changes = designDiff(original, next);
  expect(changes).toEqual(
    expect.arrayContaining([
      expect.objectContaining({ title: '单据', property: '名称', after: '新名称' }),
      expect.objectContaining({ property: '新增', after: '界面 / 卡片' }),
      expect.objectContaining({ property: '子控件顺序' }),
    ]),
  );
  expect(original.layout.children?.some((item) => item.id === 'cardForTest')).toBe(false);
});
