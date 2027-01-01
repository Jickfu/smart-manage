import type { BillControl, BillDefinition } from '../billRuntime/types';
import { containers } from './model';
import { eventName } from './designOptions';

interface SnapshotItem {
  title: string;
  attributes: Record<string, unknown>;
}

const names: Record<string, string> = {
  '@parent': '所属容器',
  '@order': '排序',
  layout: '界面',
  name: '名称',
  type: '类型',
  key: '业务键',
  tableName: '表名',
  column: '物理列',
  required: '保存必填',
  maxLength: '长度',
  category: '分类',
  rules: '取值与校验',
  options: '枚举项',
  target: '引用对象',
  objectRef: '业务对象与引用属性',
  title: '标题',
  children: '子控件顺序',
  fields: '字段顺序',
  input: '输入设置',
  width: '宽度',
  listView: '列表与查询',
  listFields: '基础列',
  operations: '操作',
  numbering: '编号规则',
  attachments: '整单附件',
  dataPolicy: '数据范围',
  businessRules: '业务规则',
  commands: '业务操作',
  sourceLockedFields: '下推字段保护',
  masterData: '基础资料设置',
  workflowEnabled: '提交时发起审批',
  plugins: '插件顺序',
  enabled: '启用',
  bindings: '参数绑定',
  triggerId: '触发字段',
  event: '事件',
  entities: '实体顺序',
  fontSize: '标题字号',
  valueFontSize: '值字号',
  defaultCollapsed: '默认收起',
  collapsible: '允许折叠',
  placeholder: '提示',
  direction: '方向',
  gap: '间距',
  maxColumns: '最大列数',
  columnSpan: '跨列',
  fullWidth: '占满整行',
};

// 逐个稳定标识比较，移动控件只变更容器的顺序，避免把全部后续字段误报为重建。
function snapshot(model: BillDefinition) {
  const items = new Map<string, SnapshotItem>();
  const fields = new Map<string, string>();
  items.set('document', {
    title: '单据',
    attributes: {
      name: model.name,
      entities: model.entities.map((entity) => entity.id),
      operations: model.operations,
      numbering: model.numbering,
      attachments: model.attachments,
      dataPolicy: model.dataPolicy,
      businessRules: model.rules,
      commands: model.commands,
      sourceLockedFields: model.sourceLockedFields,
      masterData: model.masterData,
      workflowEnabled: model.workflowEnabled ?? false,
      plugins: model.plugins.map((binding) => binding.id),
    },
  });
  items.set('list', {
    title: '列表',
    attributes: model.listView ? { listView: model.listView } : { listFields: model.listFields },
  });
  for (const section of model.entities) {
    items.set('entity:' + section.id, {
      title: section.name,
      attributes: { ...section, fields: section.fields.map((field) => field.id) },
    });
    for (const field of section.fields) {
      fields.set(field.id, field.name);
      items.set('field:' + field.id, {
        title: section.name + ' / ' + field.name,
        attributes: { ...field },
      });
    }
  }
  function visit(control: BillControl) {
    const title =
      control.title ||
      (control.type === 'Field' ? fields.get(control.fieldId ?? '') : containers[control.type]);
    items.set('layout:' + control.id, {
      title: '界面 / ' + (title || control.id),
      attributes: { ...control, children: control.children?.map((child) => child.id) },
    });
    control.children?.forEach(visit);
  }
  visit(model.layout);
  for (const binding of model.plugins)
    items.set('plugin:' + binding.id, {
      title: eventName(binding.event) + ' / ' + binding.key,
      attributes: { ...binding },
    });
  return items;
}

function describe(value: unknown) {
  if (value == null) return '—';
  if (value === true) return '是';
  if (value === false) return '否';
  if (typeof value === 'object') return JSON.stringify(value, (_key, item) => item ?? undefined);
  return String(value);
}

/** 模板差异使用稳定路径提交，界面与设计稿对照共用实体名、字段名和控件标题。 */
export function templatePathTitle(model: BillDefinition) {
  const items = snapshot(model);
  const kinds: Record<string, string> = {
    entities: 'entity',
    fields: 'field',
    children: 'layout',
    plugins: 'plugin',
  };
  return (path: string) => {
    const parts = path.split('.');
    let labels: string[] = [];
    for (const part of parts) {
      const match = /^(\w+)\[([^\]]+)\]$/.exec(part);
      const item = match && items.get(kinds[match[1]!] + ':' + match[2]);
      if (item) labels = [item.title];
      else labels.push(names[part] ?? part);
    }
    return labels.join(' / ');
  };
}

export function designDiff(saved: BillDefinition, current: BillDefinition) {
  const before = snapshot(saved);
  const after = snapshot(current);
  return Array.from(new Set([...before.keys(), ...after.keys()])).flatMap((id) => {
    const left = before.get(id);
    const right = after.get(id);
    const title = right?.title ?? left!.title;
    if (!left || !right)
      return [
        {
          id,
          title,
          property: left ? '移除' : '新增',
          before: left?.title ?? '—',
          after: right?.title ?? '—',
        },
      ];
    return Array.from(
      new Set([...Object.keys(left.attributes), ...Object.keys(right.attributes)]),
    ).flatMap((key) => {
      const original = describe(left.attributes[key]);
      const value = describe(right.attributes[key]);
      return original === value
        ? []
        : [
            {
              id: id + ':' + key,
              title,
              property: names[key] ?? key,
              before: original,
              after: value,
            },
          ];
    });
  });
}
