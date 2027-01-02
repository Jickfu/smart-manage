import { scaled } from '../../formula/decimal';
import type { BillOption } from '../../billRuntime/types';
import { quantityIssue, normalizeQuantity } from './pushQuantity';
import type {
  AllocationSource,
  BatchCommand,
  DistributionParameter,
  QuantityEntry,
  QuantityRow,
} from './types';

export type ParameterValue = string | BillOption;
export interface Allocation {
  key: string;
  selected: boolean;
  source: AllocationSource;
  row: QuantityRow;
  amount: string;
  values: Record<string, ParameterValue>;
  mergeRowId?: string;
}

export function allocationPlan(
  entry: QuantityEntry,
  rows: Allocation[],
  params: DistributionParameter[],
) {
  const totals = new Map<string, bigint>();
  const parts: BatchCommand['parts'] = [];
  for (const item of rows) {
    if (!item.selected) continue;
    const { row, source, amount, values, mergeRowId } = item;
    const prefix = source.number + ' 第 ' + row.position + ' 行，';
    const issue = quantityIssue(entry, row, amount);
    if (issue) return { error: prefix + issue, parts };
    const key = source.id + ':' + row.id;
    const total = (totals.get(key) ?? 0n) + scaled(normalizeQuantity(amount), entry.scale);
    if (total > scaled(row.remaining, entry.scale))
      return { error: prefix + '拆分合计超过剩余量', parts };
    totals.set(key, total);
    const parameters: Record<string, string> = {};
    for (const param of params) {
      const input = values[param.fieldId];
      const value = typeof input === 'string' ? input.trim() : input?.id;
      if (!value) return { error: prefix + '请填写' + param.name, parts };
      parameters[param.fieldId] = value;
    }
    parts.push({
      id: source.id,
      version: source.version,
      rowId: row.id,
      quantity: normalizeQuantity(amount),
      parameters,
      mergeRowId,
    });
  }
  return { parts, error: parts.length > 100 ? '单次最多分配 100 笔' : undefined };
}
