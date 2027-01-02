import { getBillFormHandler } from '@/domain/common/registry/domainExtensions';
import { isCalculatedField, isEnum } from '../billRuntime/billValues';
import { selectionSources } from '../billRuntime/referenceTerms';
import type { BillBinding, BillControl, BillDefinition, BillField } from '../billRuntime/types';
export const eventLabels: Record<string, string> = {
  init: '单据初始化',
  buttonClick: '按钮点击',
  beforeOperation: '操作前',
  afterOperation: '操作成功后',
  beforeAddRow: '新增行前',
  afterAddRow: '新增行后',
  beforeDeleteRow: '删除行前',
  afterDeleteRow: '删除行后',
  beforeCopyRow: '复制行前',
  afterCopyRow: '复制行后',
  beforeMoveRow: '移动行前',
  afterMoveRow: '移动行后',
  beforeReference: '选择引用前',
  afterReference: '确认引用后',
  beforeUpload: '上传附件前',
  afterUpload: '上传附件后',
  beforeRemoveAttachment: '移除附件前',
  afterRemoveAttachment: '移除附件后',
  unload: '单据卸载',
  change: '值改变',
  beforeQuery: '查询前',
  afterQuery: '查询后',
  selectionChanged: '选中行改变',
  beforeOpen: '打开单据前',
  afterClose: '关闭单据后',
  validate: '校验',
  beforeWrite: '写入前',
  afterWrite: '写入后',
};
const masterEvents: Record<string, string> = {
  init: '资料初始化',
  unload: '资料卸载',
  beforeOpen: '打开资料前',
  afterClose: '关闭资料后',
};
export function eventName(event: string, definition?: BillDefinition) {
  const stage = event.split('.')[1]!;
  return (definition?.masterData ? masterEvents[stage] : undefined) ?? eventLabels[stage] ?? event;
}
export function hasActions(node: BillControl, definition: BillDefinition) {
  return node.id === definition.layout.id || node.type === 'Field' || node.type === 'EntryTable';
}

export function fieldOptions(fields: BillField[]) {
  return fields.map((field) => ({ value: field.id, label: field.name + ' · ' + field.key }));
}

export function sameKind(field: BillField, other: BillField) {
  return (
    field.type === other.type &&
    (field.category ?? null) === (other.category ?? null) &&
    field.objectRef?.objectKey === other.objectRef?.objectKey &&
    (field.target ?? null) === (other.target ?? null)
  );
}

export function enabledCodes(field: BillField) {
  return new Set(field.options?.filter((item) => !item.disabled).map((item) => item.value));
}

/** 同行默认值只复制编码。编辑枚举项时只核对本次停用或恢复的编码，预览时校验完整集合。 */
export function canDefaultFrom(target: BillField, source: BillField, affected?: Set<string>) {
  if (target.id === source.id || !sameKind(target, source)) return false;
  if (!isEnum(target)) return true;
  const available = enabledCodes(target);
  return !source.options?.some(
    (option) =>
      !option.disabled && (!affected || affected.has(option.value)) && !available.has(option.value),
  );
}

export function canCopyValue(source: BillField, target: BillField) {
  if (source.id === target.id || !sameKind(source, target)) return false;
  // 与服务端的选项列表比较一致，JSON 对象属性的排列顺序不参与判断。
  if (!source.options || !target.options) return !source.options && !target.options;
  return (
    source.options.length === target.options.length &&
    source.options.every((item, index) => {
      const other = target.options?.[index];
      return (
        other &&
        item.value === other.value &&
        item.label === other.label &&
        (item.disabled ?? null) === (other.disabled ?? null)
      );
    })
  );
}

export function acceptsDraftValue(field: BillField) {
  return !(field.rules?.hidden || field.rules?.readOnly || field.rules?.sumFieldId);
}

export function canBindField(
  definition: BillDefinition,
  binding: BillBinding,
  parameter: string,
  field: BillField,
) {
  if (
    !binding.event.startsWith('form.') ||
    !getBillFormHandler(binding.key)?.writable.includes(parameter)
  )
    return true;
  return (
    field.id !== binding.triggerId &&
    acceptsDraftValue(field) &&
    !isCalculatedField(definition, field.id)
  );
}

/** 删除字段和修改类型共用引用清单，条件和候选过滤引用的也是来源字段。 */
export function fieldDependencies(field: BillField) {
  const rules = field.rules;
  return [
    { label: '下限', id: rules?.minFieldId },
    { label: '上限', id: rules?.maxFieldId },
    { label: '默认值', id: rules?.defaultFieldId },
    { label: '分录合计', id: rules?.sumFieldId },
    { label: '显示条件', id: rules?.visibleWhen?.fieldId, condition: rules?.visibleWhen },
    { label: '必填条件', id: rules?.requiredWhen?.fieldId, condition: rules?.requiredWhen },
    { label: '只读条件', id: rules?.readOnlyWhen?.fieldId, condition: rules?.readOnlyWhen },
    { label: '候选过滤', id: rules?.filter?.fieldId, filter: rules?.filter },
    ...Array.from(
      new Set(selectionSources(rules?.selection).map((source) => source.fieldId)),
      (id) => ({
        label: '候选过滤',
        id,
        selection: rules?.selection,
        condition: undefined,
        filter: undefined,
      }),
    ),
  ];
}
