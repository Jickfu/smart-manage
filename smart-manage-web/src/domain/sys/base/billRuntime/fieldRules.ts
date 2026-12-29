import type { BillField, BillEntity } from './types';
import { rawValue, isEmpty } from './billValues';
import type { Condition } from './fieldTypes';

export function fieldKey(entity: BillEntity, id?: string | null) {
  return entity.fields.find((field) => field.id === id)?.key;
}

export function equalFieldValues(field: BillField, left: unknown, right: unknown) {
  const first = rawValue(left);
  const second = rawValue(right);
  if (isEmpty(first) && isEmpty(second)) return true;
  if (Array.isArray(first) && Array.isArray(second))
    return first.length === second.length && first.every((item, index) => item === second[index]);
  if (
    (field.type === 'DECIMAL' || field.type === 'INTEGER') &&
    typeof first === 'string' &&
    typeof second === 'string'
  )
    return compareField(field, first, second) === 0;
  return first === second;
}

export function matches(condition: Condition, entity: BillEntity, values: Record<string, unknown>) {
  const source = fieldKey(entity, condition.fieldId);
  if (!source) return false;
  const value = rawValue(values[source]);
  const type = entity.fields.find((field) => field.key === source);
  const equal = !!type && equalFieldValues(type, value, condition.value);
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

export function fieldState(field: BillField, entity: BillEntity, values: Record<string, unknown>) {
  const rules = field.rules;
  const read = (id?: string | null) => rawValue(values[fieldKey(entity, id) ?? '']);
  return {
    hidden:
      !!rules?.hidden || (!!rules?.visibleWhen && !matches(rules.visibleWhen, entity, values)),
    readOnly: !!(
      rules?.readOnly ||
      rules?.sumFieldId ||
      (rules?.readOnlyWhen && matches(rules.readOnlyWhen, entity, values))
    ),
    required: !!(
      field.required ||
      (rules?.requiredWhen && matches(rules.requiredWhen, entity, values))
    ),
    lower: read(rules?.minFieldId),
    upper: read(rules?.maxFieldId),
    filterValue: read(rules?.filter?.fieldId),
  };
}

// 金额的比较和分录合计共用定点整数，不经过浮点数。
function scaled(value: string, scale: number) {
  const [whole = '0', fraction = ''] = value.replace(/^-/, '').split('.');
  return BigInt(whole + fraction.padEnd(scale, '0')) * (value.startsWith('-') ? -1n : 1n);
}
export function compareField(field: BillField, value: string, bound: string) {
  if (field.type === 'DATE') return value.localeCompare(bound);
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
  if (!places) return String(sum);
  const digits = String(sum < 0n ? -sum : sum).padStart(places + 1, '0');
  return (sum < 0n ? '-' : '') + digits.slice(0, -places) + '.' + digits.slice(-places);
}
