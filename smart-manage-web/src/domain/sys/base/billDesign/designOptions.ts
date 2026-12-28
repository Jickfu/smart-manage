import type { BillControl, BillDefinition, BillField } from '../billRuntime/types';
export const eventLabels: Record<string, string> = {
  init: '单据初始化',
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
export function eventName(event: string) {
  return eventLabels[event.split('.')[1]!] ?? event;
}
export function hasActions(node: BillControl, definition: BillDefinition) {
  return node.id === definition.layout.id || node.type === 'Field';
}

export function fieldOptions(fields: BillField[]) {
  return fields.map((field) => ({ value: field.id, label: field.name + ' · ' + field.key }));
}

export function sameKind(field: BillField, other: BillField) {
  return (
    field.type === other.type &&
    (field.category ?? null) === (other.category ?? null) &&
    (field.target ?? null) === (other.target ?? null)
  );
}
