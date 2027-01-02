import { serviceFields } from './commands';
import { listUsesField } from '../billRuntime/listModel';
import { fieldTypes } from '../billRuntime/fieldTypes';
import { editCommands } from '../billRuntime/commandModel';
import { generateUUID } from '@/utils';
import type {
  BillControl,
  BillDefinition,
  BillEntity,
  BillField,
  BillObjectReference,
  MasterDataSettings,
} from '../billRuntime/types';
import { ruleInputs } from '../billRuntime/businessRules';
import { fieldDependencies } from './designOptions';

export { fieldTypes };
export const containers = {
  Flex: '伸缩容器',
  Card: '卡片',
  FieldPanel: '字段布局面板',
  EntryTable: '分录表格',
} as const;
export type Tool = keyof typeof containers | BillField['type'] | 'Multiline';
export type Placement =
  | { kind: 'create'; tool: Tool }
  | { kind: 'move'; id: string }
  | { kind: 'bind'; id: string };
export type Side = 'before' | 'after' | 'inside';

export const designId = () => 'd' + generateUUID().replaceAll('-', '').slice(0, 20);
export const columnName = (key: string) =>
  key.replace(/[A-Z]/g, (char) => '_' + char.toLowerCase());
export const tableName = (domain: string, code: string) => 't_' + domain + '_' + code;

export { validCode } from '@/domain/common/registry/publishedIdentity';

export function newDefinition(
  appKey: string,
  code: string,
  name: string,
  table: string,
  master?: Pick<MasterDataSettings, 'scope' | 'structure'> & { group?: BillObjectReference | null },
): BillDefinition {
  const definition: BillDefinition = {
    objectKey: appKey + '.' + code,
    name,
    entities: [{ id: designId(), key: 'head', name: '单据头', tableName: table, fields: [] }],
    layout: {
      type: 'Flex',
      id: designId(),
      direction: 'column',
      gap: 10,
      children: [
        { type: 'FieldPanel', id: designId(), title: '基本信息', maxColumns: 4, children: [] },
      ],
    },
    listFields: [],
    operations: ['save'],
    workflowEnabled: false,
    plugins: [],
  };
  if (!master) return definition;
  // 名称和分组属于正式业务字段。控制层、查询列和引用关系均绑定同一个稳定字段标识。
  const head = definition.entities[0]!;
  head.name = '基本资料';
  head.fields = [
    {
      id: designId(),
      key: 'name',
      column: 'name',
      name: '名称',
      type: 'TEXT',
      required: true,
      maxLength: 255,
    },
  ];
  const settings: MasterDataSettings = {
    structure: master.structure,
    scope: master.scope,
    lookupFields: [],
  };
  if (master.structure === 'GROUPED') {
    settings.groupFieldId = designId();
    head.fields.push({
      id: settings.groupFieldId,
      key: 'category',
      column: 'category',
      name: '分组',
      type: 'REFERENCE',
      target: 'BILL',
      required: true,
      objectRef: master.group,
    });
  }
  definition.layout.children![0]!.children = head.fields.map((field) => ({
    type: 'Field',
    id: designId(),
    fieldId: field.id,
  }));
  definition.listFields = head.fields.map((field) => field.id);
  definition.operations = ['save', 'enable', 'disable'];
  definition.masterData = settings;
  return definition;
}

export function designIndex(definition: BillDefinition) {
  const controls = new Map<string, BillControl>();
  const parents = new Map<string, BillControl>();
  const fields = new Map<string, BillField>();
  const owners = new Map<string, BillEntity>();
  const bindings = new Map<string, BillControl>();
  function add(node: BillControl, parent?: BillControl) {
    controls.set(node.id, node);
    if (parent) parents.set(node.id, parent);
    if (node.fieldId) bindings.set(node.fieldId, node);
    if (node.entityId) bindings.set(node.entityId, node);
    node.children?.forEach((child) => add(child, node));
  }
  add(definition.layout);
  const entities = new Map(definition.entities.map((entity) => [entity.id, entity]));
  for (const entity of definition.entities) {
    for (const field of entity.fields) {
      fields.set(field.id, field);
      owners.set(field.id, entity);
    }
  }
  const caption = (node: BillControl) =>
    (node.title && node.title === parents.get(node.id)?.title && node.type !== 'Field'
      ? containers[node.type]
      : node.title) ||
    (node.fieldId && fields.get(node.fieldId)?.name) ||
    (node.entityId && entities.get(node.entityId)?.name) ||
    (node === definition.layout
      ? '页面主体（Flex）'
      : node.type === 'Field'
        ? '未绑定字段'
        : containers[node.type]);
  const toolbar = new Map(
    editCommands(definition).map((item) => [toolbarArea + ':' + item.key, item]),
  );
  return { controls, parents, fields, owners, entities, bindings, caption, toolbar };
}

export type DesignIndex = ReturnType<typeof designIndex>;
export interface Change {
  definition: BillDefinition;
  selected: string;
}

function nextKey(
  prefix: string,
  used: readonly string[],
  columns: readonly (string | null | undefined)[] = [],
) {
  let serial = 1;
  while (used.includes(prefix + serial) || columns.includes(columnName(prefix + serial))) serial++;
  return prefix + serial;
}
function newField(entity: BillEntity, type: BillField['type']): BillField {
  const prefix = type
    .toLowerCase()
    .replace(/_([a-z])/g, (_, letter: string) => letter.toUpperCase());
  // 已有字段可能手工指定了不同于业务键的列名，创建和复制时两者都要避开。
  const key = nextKey(
    prefix,
    entity.fields.map((field) => field.key),
    entity.fields.map((field) => field.column),
  );
  return {
    id: designId(),
    key,
    name: fieldTypes[type] + key.replace(/^\D+/, ''),
    type,
    column: columnName(key),
    ...defaults(type),
  };
}

export function defaults(type: BillField['type']) {
  return {
    maxLength: type === 'TEXT' ? 255 : undefined,
    precision: type === 'DECIMAL' ? 16 : undefined,
    scale: type === 'DECIMAL' ? 2 : undefined,
  };
}

function hostEntity(definition: BillDefinition, container: BillControl) {
  if (container.type === 'FieldPanel') return definition.entities[0];
  if (container.type === 'EntryTable')
    return definition.entities.find((entity) => entity.id === container.entityId);
}

/** 新建、拖动和批量布局都须检查移动后的整棵子树。 */
export function fitsLayout(index: DesignIndex, parent: BillControl, node: BillControl) {
  let ancestors = 0;
  for (let cursor: BillControl | undefined = parent; cursor; cursor = index.parents.get(cursor.id))
    ancestors++;
  function fits(item: BillControl, depth: number): boolean {
    return depth < 12 && (!item.children || item.children.every((child) => fits(child, depth + 1)));
  }
  return fits(node, ancestors);
}

// 画布和大纲只使用这一条放置命令。先在副本中检查目标，再一次性提交布局与新字段。
export function place(
  definition: BillDefinition,
  action: Placement,
  targetId: string,
  side: Side = 'inside',
): Change | string {
  const next = structuredClone(definition);
  const index = designIndex(next);
  const target = index.controls.get(targetId);
  if (!target) return '请选择放置位置';
  const parent = side === 'inside' ? target : index.parents.get(targetId);
  if (!parent) return '不能移到单据根节点之外';
  const owner = hostEntity(next, parent);
  let node: BillControl;
  if (action.kind === 'move') {
    const existing = index.controls.get(action.id);
    const previous = index.parents.get(action.id);
    if (!existing || !previous || target === existing) return '请选择其他放置位置';
    for (
      let cursor: BillControl | undefined = parent;
      cursor;
      cursor = index.parents.get(cursor.id)
    ) {
      if (cursor === existing) return '不能把容器移到它的子项中';
    }
    previous.children = previous.children?.filter((child) => child !== existing);
    node = existing;
  } else if (action.kind === 'bind') {
    if (index.bindings.has(action.id)) return '该字段或分录已在画布中';
    const entity = index.entities.get(action.id);
    if (entity && entity !== next.entities[0]) {
      node = {
        type: 'EntryTable',
        id: designId(),
        entityId: entity.id,
        children: entity.fields.map((field) => ({
          type: 'Field',
          id: designId(),
          fieldId: field.id,
        })),
      };
    } else {
      node = { type: 'Field', id: designId(), fieldId: action.id };
    }
  } else if (action.tool === 'Card') {
    node = { type: 'Card', id: designId(), title: '卡片', collapsible: true, children: [] };
  } else if (action.tool === 'Flex') {
    node = { type: 'Flex', id: designId(), direction: 'row', gap: 10, children: [] };
  } else if (action.tool === 'FieldPanel') {
    node = { type: 'FieldPanel', id: designId(), title: '字段分组', maxColumns: 4, children: [] };
  } else if (action.tool === 'EntryTable') {
    if (definition.masterData) return '基础资料不支持分录表格';
    if (next.entities.length >= 9) return '一张单据最多允许 8 个分录';
    const key = nextKey(
      'entry',
      next.entities.map((entity) => entity.key),
    );
    const entity = {
      id: designId(),
      key,
      name: '明细' + key.slice(5),
      tableName: next.entities[0]!.tableName + '_' + key,
      fields: [],
    };
    next.entities.push(entity);
    node = { type: 'EntryTable', id: designId(), entityId: entity.id, children: [] };
  } else {
    if (!owner) return '请放到字段布局面板或分录表格中';
    if (owner.fields.length >= 100) return '每个实体最多允许 100 个字段';
    const field = newField(owner, action.tool === 'Multiline' ? 'TEXT' : action.tool);
    owner.fields.push(field);
    index.owners.set(field.id, owner);
    node = { id: designId(), type: 'Field', fieldId: field.id };
    if (action.tool === 'Multiline') {
      node.multiline = true;
      if (parent.type === 'FieldPanel') node.fullWidth = true;
    }
  }
  if (node.type === 'Field') {
    if (!owner || owner !== index.owners.get(node.fieldId!)) return '字段只能放入所属实体的布局';
    if (parent.type === 'EntryTable' && node.multiline) return '分录列不支持多行文本';
  } else if (node.type === 'Card' && parent !== next.layout) {
    return '卡片只能放入页面主体';
  } else if (parent.type !== 'Flex' && parent.type !== 'Card') {
    return '请将面板或容器放入伸缩容器或卡片';
  }
  // 改变宿主时不再保留旧父级专属的排列参数。
  if (parent.type !== 'Flex' && parent.type !== 'Card') {
    delete node.grow;
    if (parent.type !== 'EntryTable') delete node.width;
  }
  // 移动容器时必须把子树也算入嵌套深度，避免产生无法再保存的草稿。
  if (action.kind !== 'move' && index.controls.size + 1 + (node.children?.length ?? 0) > 1500)
    return '最多允许 1500 个控件';
  if (!fitsLayout(index, parent, node)) return '控件嵌套最多 12 层';
  const children = (parent.children ??= []);
  const insertion =
    side === 'inside' ? children.length : children.indexOf(target) + (side === 'after' ? 1 : 0);
  children.splice(insertion, 0, node);
  return { definition: next, selected: node.id };
}

/** 只复制同一容器的字段定义及展示属性，沿用新增命令的标识分配和容器检查。 */
export function copyFieldControl(definition: BillDefinition, id: string): Change | string {
  const index = designIndex(definition);
  const node = index.controls.get(id);
  const field = node?.fieldId && index.fields.get(node.fieldId);
  if (node?.type !== 'Field' || !field) return '请选择要复制的字段控件';
  const rules = structuredClone(field.rules);
  if (rules) {
    if (rules.sumFieldId || rules.readOnly || rules.hidden)
      return '合计、只读或隐藏字段不能直接复制，请单独新增字段并配置取值';
    const { visibleWhen, requiredWhen } = rules;
    const differentCondition =
      requiredWhen &&
      (requiredWhen.fieldId !== visibleWhen?.fieldId ||
        requiredWhen.operator !== visibleWhen?.operator ||
        requiredWhen.value !== visibleWhen?.value);
    if (visibleWhen && (field.required || rules.submitRequired || differentCondition))
      return '该字段的必填规则依赖默认值，请单独新增字段并配置取值';
    // 取值来源及填入方式不随控件复制。保留条件组对单头或同行字段的稳定绑定。
    delete rules.defaultValue;
    delete rules.defaultSource;
    delete rules.defaultFieldId;
    delete rules.referenceProperty;
    delete rules.onlyEmpty;
  }
  const change = place(definition, { kind: 'create', tool: field.type }, id, 'after');
  if (typeof change === 'string') return change;
  const next = designIndex(change.definition);
  const control = next.controls.get(change.selected)!;
  const copy = next.fields.get(control.fieldId!)!;
  const owner = next.owners.get(copy.id)!;
  const baseName = field.name.slice(0, 94);
  const name = nextKey(
    baseName + '副本',
    owner.fields.map((item) => item.name),
  );
  Object.assign(copy, {
    name,
    rules,
    required: field.required,
    maxLength: field.maxLength,
    precision: field.precision,
    scale: field.scale,
    options: structuredClone(field.options),
    category: field.category,
    target: field.target,
    objectRef: structuredClone(field.objectRef),
  });
  Object.assign(control, {
    title: node.title ? node.title.slice(0, 94) + name.slice(baseName.length) : undefined,
    input: structuredClone(node.input),
    multiline: node.multiline,
    placeholder: node.placeholder,
    width: node.width,
    columnSpan: node.columnSpan,
    fullWidth: node.fullWidth,
    ...controlStyle(node),
  });
  return change;
}

const styleKeys = [
  'bold',
  'fontSize',
  'color',
  'valueFontSize',
  'valueColor',
  'valueBackground',
  'valueAlign',
] as const;
export type FieldStyle = Pick<BillControl, (typeof styleKeys)[number]>;
function controlStyle(source: FieldStyle): FieldStyle {
  return Object.fromEntries(
    styleKeys.filter((key) => source[key] !== undefined).map((key) => [key, source[key]]),
  );
}

/** 只修改显式设置的通用样式，不覆盖各自的布局、绑定和输入控件参数。 */
export function batchFieldStyle(definition: BillDefinition, ids: string[], style: FieldStyle) {
  const next = structuredClone(definition);
  const { controls } = designIndex(next);
  const patch = controlStyle(style);
  let changed = false;
  for (const id of ids) {
    const node = controls.get(id);
    if (node?.type !== 'Field') continue;
    if (styleKeys.some((key) => patch[key] !== undefined && patch[key] !== node[key])) {
      Object.assign(node, patch);
      changed = true;
    }
  }
  return changed ? next : definition;
}

/** 控件面板只展示当前容器可直接放置的工具，拖放和点击再由 place 做完整检查。 */
export function acceptsTool(definition: BillDefinition, node: BillControl, tool: Tool) {
  if (tool === 'Card') return node === definition.layout;
  if (Object.hasOwn(containers, tool)) {
    return (
      (node.type === 'Flex' || node.type === 'Card') &&
      (tool !== 'EntryTable' || (!definition.masterData && definition.entities.length < 9))
    );
  }
  if (node.type === 'EntryTable' && tool === 'Multiline') return false;
  const owner = hostEntity(definition, node);
  return Boolean(owner && owner.fields.length < 100);
}

export function removeControl(definition: BillDefinition, id: string): Change | undefined {
  const next = structuredClone(definition);
  const parent = designIndex(next).parents.get(id);
  if (!parent) return;
  parent.children = parent.children?.filter((control) => control.id !== id);
  return { definition: next, selected: parent.id };
}

export function deleteUnbound(
  definition: BillDefinition,
  id: string,
  installed?: BillDefinition | null,
): Change | string {
  const next = structuredClone(definition);
  const index = designIndex(next);
  const entity = index.entities.get(id);
  if (next.masterData) {
    if (index.fields.get(id)?.key === 'name' || id === next.masterData.groupFieldId)
      return '基础资料的名称和分组字段不能删除';
    if (next.masterData.lookupFields.includes(id)) return '请先从选择列中移除此字段';
  }
  if (index.bindings.has(id) || entity === next.entities[0]) return '请先从布局移除此项';
  if (
    installed?.entities.some(
      (item) => item.id === id || item.fields.some((field) => field.id === id),
    )
  )
    return '已发布的实体或字段不能删除';
  if (
    next.entities.some(
      (section) =>
        section.parentEntryId === id ||
        section.parentQuantityFieldId === id ||
        section.quantityFieldId === id,
    )
  )
    return '请先解除父子分录或数量核对关联';
  if (entity && next.listView?.detailId === entity.id) return '请先调整列表的明细分页方式';
  const removed = new Set(entity ? entity.fields.map((field) => field.id) : [id]);
  if (
    (next.dataPolicy?.selfField && removed.has(next.dataPolicy.selfField)) ||
    next.sourceLockedFields?.some((fieldId) => removed.has(fieldId))
  )
    return '请先解除权限控制中对字段的引用';
  if (Array.from(removed).some((fieldId) => listUsesField(next, fieldId)))
    return '请先移除列表列、查询或排序中对字段的引用';
  for (const field of index.fields.values()) {
    if (!field.rules || removed.has(field.id)) continue;
    if (fieldDependencies(field).some(({ id }) => id && removed.has(id)))
      return '请先解除“' + field.name + '”的字段规则引用';
  }
  const businessRule = next.rules?.find(
    (rule) =>
      removed.has(rule.targetId) || [...ruleInputs(rule)].some((input) => removed.has(input)),
  );
  if (businessRule) return '请先解除业务规则“' + businessRule.name + '”对字段的引用';
  if (
    next.commands?.some(
      (command) =>
        (command.enabledWhen && removed.has(command.enabledWhen.fieldId)) ||
        [...Object.values(command.bindings ?? {}), ...serviceFields(command)].some((fieldId) =>
          removed.has(fieldId),
        ),
    )
  )
    return '请先解除操作对字段的引用';
  if (
    next.plugins.some(
      (plugin) =>
        (entity && (entity.id === plugin.triggerId || entity.id === plugin.entityId)) ||
        (plugin.triggerId && removed.has(plugin.triggerId)) ||
        Object.values(plugin.bindings).some((fieldId) => removed.has(fieldId)),
    )
  ) {
    return '请先解除插件对字段的引用';
  }
  if (entity) next.entities = next.entities.filter((item) => item !== entity);
  else {
    const owner = index.owners.get(id);
    if (!owner) return '未找到字段';
    owner.fields = owner.fields.filter((field) => field.id !== id);
  }
  return { definition: next, selected: next.layout.id };
}

/** 固定区域由标准编辑页生成，大纲独立展示，不写入业务字段或控件树。 */
export { systemFields } from '../billRuntime/listModel';
export const documentArea = ':document';
export const attachmentArea = ':attachments';
export const systemArea = 'sys';
export const toolbarArea = ':toolbar';
