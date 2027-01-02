import { normalizeDateTimeText } from '@/domain/common/component/beijingTime';
import { scaled, plain } from '../formula/decimal';
import type { BillField, BillEntity } from './types';
import { rawValue, isEmpty } from './billValues';
import type { Condition } from './fieldTypes';

export function fieldKey(entity: BillEntity, id?: string | null) {
  return entity.fields.find((field) => field.id === id && field.access !== 'HIDDEN')?.key;
}

export function equalFieldValues(field: BillField, left: unknown, right: unknown) {
  const first = rawValue(left);
  const second = rawValue(right);
  if (isEmpty(first) && isEmpty(second)) return true;
  if (Array.isArray(first) && Array.isArray(second))
    return first.length === second.length && first.every((item, index) => item === second[index]);
  if (
    (field.type === 'DECIMAL' || field.type === 'INTEGER' || field.type === 'DATETIME') &&
    typeof first === 'string' &&
    typeof second === 'string'
  )
    return compareField(field, first, second) === 0;
  return first === second;
}

export function matches(condition: Condition, entity: BillEntity, values: Record<string, unknown>) {
  const source = entity.fields.find((field) => field.id === condition.fieldId);
  if (!source) return false;
  // 无权读取的条件来源无法在本地判定，不能当成空值触发显隐、必填或原值恢复。
  if (source.access === 'HIDDEN') return undefined;
  const value = rawValue(values[source.key]);
  const equal = equalFieldValues(source, value, condition.value);
  switch (condition.operator) {
    case 'EMPTY':
      return isEmpty(value);
    case 'NOT_EMPTY':
      return !isEmpty(value);
    case 'CONTAINS':
      return Array.isArray(value)
        ? value.includes(condition.value)
        : typeof value === 'string' && value.includes(String(condition.value));
    case 'EQ':
      return equal;
    case 'NE':
      return !equal;
  }
}

export function fieldState(
  field: BillField,
  entity: BillEntity,
  values: Record<string, unknown>,
  pending?: (id: string) => boolean,
) {
  const rules = field.rules;
  const read = (id?: string | null) =>
    id && pending?.(id) ? undefined : rawValue(values[fieldKey(entity, id) ?? '']);
  const test = (condition?: Condition | null) =>
    condition && !pending?.(condition.fieldId) ? matches(condition, entity, values) : undefined;
  return {
    hidden: field.access === 'HIDDEN' || !!rules?.hidden || test(rules?.visibleWhen) === false,
    readOnly: !!(field.access || rules?.readOnly || rules?.sumFieldId || test(rules?.readOnlyWhen)),
    required: !!(field.required || test(rules?.requiredWhen)),
    lower: read(rules?.minFieldId),
    upper: read(rules?.maxFieldId),
    filterValue: read(rules?.filter?.fieldId),
  };
}

export function compareField(field: Pick<BillField, 'type'>, value: string, bound: string) {
  if (field.type === 'DATE') return value.localeCompare(bound);
  if (field.type === 'DATETIME') {
    const first = normalizeDateTimeText(value);
    const second = normalizeDateTimeText(bound);
    if (!first || !second) return Number.NaN;
    return first === second ? 0 : first > second ? 1 : -1;
  }
  // 编辑中的不完整数字留给格式校验处理，不能交给 BigInt。
  if (![value, bound].every((text) => /^-?\d+(\.\d+)?$/.test(text))) return Number.NaN;
  const scale = Math.max(value.split('.')[1]?.length ?? 0, bound.split('.')[1]?.length ?? 0);
  const diff = scaled(value, scale) - scaled(bound, scale);
  return diff === 0n ? 0 : diff > 0n ? 1 : -1;
}

export function sumValues(values: unknown[], scale: number, targetScale = scale) {
  let sum = 0n;
  for (const raw of values) {
    if (isEmpty(raw)) continue;
    const value = String(raw);
    if (!/^-?\d+(\.\d+)?$/.test(value) || (value.split('.')[1]?.length ?? 0) > scale) return null;
    sum += scaled(value, scale);
  }
  // 合计精度可能低于分录。只删除超出目标精度的尾零，非零位交给目标字段校验，绝不舍入。
  let places = scale;
  while (places > targetScale && sum % 10n === 0n) {
    sum /= 10n;
    places--;
  }
  return plain(sum, places);
}
