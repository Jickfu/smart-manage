import type { BillObjectField } from '../billObject/types';
import type { CandidateData } from './types';
export function candidateValue(
  field: Pick<BillObjectField, 'key'> & {
    options?: ReadonlyArray<{ value: string; label: string }> | null;
  },
  row: CandidateData,
) {
  const value = row.values[field.key];
  if (value == null) return '—';
  if (typeof value === 'boolean') return value ? '是' : '否';
  const text = (item: string) =>
    row.references[field.key]?.find((option) => option.id === item)?.name ??
    field.options?.find((option) => option.value === item)?.label ??
    item;
  return Array.isArray(value) ? value.map(text).join('、') : text(value);
}
