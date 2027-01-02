import { normalizeDateTimeText } from '@/domain/common/component/beijingTime';
import { isMultiple } from './billValues';
import { columnKey, type ListSource } from './listModel';
import type { BillListFilter } from './listTypes';
import { selectionIds } from './referenceSelection';
import type { BillDefinition, BillField } from './types';

export interface ListReferenceContext {
  definition: BillDefinition;
  filters: BillListFilter[];
}

function singleValue(field: BillField, item: BillListFilter) {
  if (!['EQ', 'IN'].includes(item.operator) || item.values.length !== 1) return;
  const value = item.values[0];
  if (!value?.trim()) return;
  if (field.type === 'BOOLEAN') {
    if (value === 'true') return true;
    if (value === 'false') return false;
    return;
  }
  if (field.type === 'DATETIME') return normalizeDateTimeText(value);
  // 引用来源传原 ID，属性由目标提供方按当前授权读取。
  return value;
}

/** 列表没有正在编辑的单据，只从当前单头或同一明细行的明确等值条件构造候选上下文。 */
export function listSelectionInputs(
  context: ListReferenceContext | undefined,
  source: ListSource,
  preview: boolean,
) {
  const rules = source.field.rules;
  if (!context || !(preview ? rules?.selection?.applyToList : rules?.selectionForList)) return;
  const { definition, filters } = context;
  const view = definition.listView;
  const inputs: Record<string, string | boolean> = {};
  for (const id of selectionIds(source.field)) {
    const head = definition.entities[0]?.fields.find((field) => field.id === id);
    const field = head ?? source.entity.fields.find((item) => item.id === id);
    if (!field || field.access === 'HIDDEN' || isMultiple(field)) continue;
    const grouped = !head && source.entity.id !== view?.detailId;
    if (grouped && view?.separateRows) continue;
    // 单头模式下表头反映分录首行或汇总值，不能用它推断某个实际分录的输入。
    const column = !grouped && view?.columns.find((item) => item.path === id && item.filterable);
    const candidates = filters.filter(
      (item) => item.path === id || (column && item.path === columnKey(column)),
    );
    const values = new Set(candidates.map((item) => singleValue(field, item)));
    const [value] = values;
    if (values.size === 1 && value !== undefined) inputs[id] = value;
  }
  return inputs;
}
