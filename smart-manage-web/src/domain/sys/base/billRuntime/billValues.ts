import { useUserStore } from '@/stores/user';
import type { BillCommand } from './api';
import type {
  BillDefinition,
  BillEntity,
  BillField,
  BillRecord,
  BillRow,
  BillValues,
  BillVersion,
} from './types';

export function isReference(field: BillField) {
  return ['USER', 'ORG', 'BASIC', 'REFERENCE', 'MULTI_REFERENCE'].includes(field.type);
}

export function isMultiple(field: BillField) {
  return field.type === 'MULTI_ENUM' || field.type === 'MULTI_REFERENCE';
}

export function isEnum(field: BillField) {
  return field.type === 'ENUM' || field.type === 'MULTI_ENUM';
}

export function rawValue(value: unknown): unknown {
  if (Array.isArray(value)) return value.map(rawValue);
  return value && typeof value === 'object' && 'id' in value ? value.id : value;
}

export function referenceLabel(
  field: BillField,
  item: { name?: string; number?: string; id?: string },
) {
  const display = field.rules?.display;
  if (display === 'both' && item.number)
    return [item.number, item.name].filter(Boolean).join(' · ');
  return (display === 'number' && item.number) || item.name || item.id || '';
}

export function isEmpty(value: unknown) {
  return value == null || value === '' || (Array.isArray(value) && !value.length);
}

function reference(field: BillField, row: BillRow, id: string) {
  const labels = row.labels;
  const key = Array.isArray(row.values[field.key]) ? field.key + '.' + id : field.key;
  return {
    id,
    number: labels?.[key + '.number'],
    name: labels?.[key + '.name'] || labels?.[key] || id,
  };
}

export function displayItem(field: BillField, row: BillRow, id: string) {
  return isReference(field)
    ? referenceLabel(field, reference(field, row, id))
    : (field.options?.find((option) => option.value === id)?.label ?? id);
}

export function displayValue(field: BillField, row: BillRow) {
  const value = row.values[field.key];
  if (isEmpty(value)) return '';
  if (isEnum(field) || isReference(field)) {
    const items = Array.isArray(value) ? value : [String(value)];
    return items.map((id) => displayItem(field, row, id)).join('、');
  }
  if (typeof value === 'boolean') return value ? '是' : '否';
  return String(value);
}

/** Form 内引用保存显示值，其他字段保持文本或布尔类型，避免 bigint 或金额经过 JS 浮点。 */
export function formValuesFor(
  entity: BillEntity,
  source?: BillRow,
  bizDate?: string,
): Record<string, unknown> {
  const user = useUserStore.getState().userInfo;
  const values: Record<string, unknown> = {};
  const visiting = new Set<string>();
  function resolve(field: BillField): unknown {
    if (Object.hasOwn(values, field.key)) return values[field.key];
    if (visiting.has(field.id)) return null;
    visiting.add(field.id);
    const rules = field.rules;
    let value: unknown = source ? source.values[field.key] : rules?.defaultValue;
    if (!source) {
      if (rules?.defaultSource === 'USER' && user)
        value = { id: user.id, name: user.name, number: user.number };
      if (rules?.defaultSource === 'ORG' && user?.currentOrgId)
        value = { id: user.currentOrgId, name: user.currentOrgName };
      if (rules?.defaultSource === 'BIZ_DATE') value = bizDate;
      if (rules?.defaultSource === 'FIELD') {
        const from = entity.fields.find((other) => other.id === rules.defaultFieldId);
        if (from) value = resolve(from);
      }
      if (rules?.sumFieldId) value = '0';
    }
    if (isReference(field) && !isEmpty(value)) {
      const convert = (item: unknown) =>
        typeof item === 'string' ? reference(field, source ?? { values: {} }, item) : item;
      value = Array.isArray(value) ? value.map(convert) : convert(value);
    }
    values[field.key] = value ?? null;
    return values[field.key];
  }
  entity.fields.forEach(resolve);
  return values;
}

export function initialBillValues(definition: BillDefinition, today: string, detail?: BillRecord) {
  const [head, ...tables] = definition.entities;
  return {
    number: detail?.number,
    bizDate: detail?.bizDate ?? today,
    values: formValuesFor(head!, detail, today),
    entries: Object.fromEntries(
      tables.map((entity) => [
        entity.key,
        (detail?.entries[entity.key] ?? []).map((row) => ({
          id: row.id,
          values: formValuesFor(entity, row),
        })),
      ]),
    ),
  };
}

function commandValues(entity: BillEntity, formValues?: Record<string, unknown>): BillValues {
  return Object.fromEntries(
    entity.fields.map((field) => {
      const raw = formValues?.[field.key];
      const value = rawValue(raw);
      if (isMultiple(field)) return [field.key, Array.isArray(value) ? value.map(String) : []];
      return [
        field.key,
        isEmpty(value) ? null : field.type === 'BOOLEAN' ? value === true : String(value),
      ];
    }),
  );
}

/** 按定义逐个构造完整写命令，不回传控件说明、显示列或状态。 */
export function buildBillCommand(
  definition: BillDefinition,
  published: BillVersion & { expectedOrgId: string },
  values: Record<string, unknown>,
  detail?: BillRecord,
): BillCommand {
  const [head, ...tables] = definition.entities;
  const inputs = values.entries as
    | Record<string, { id?: string; values?: Record<string, unknown> }[]>
    | undefined;
  return {
    ...published,
    id: detail?.id,
    version: detail?.version,
    bizDate: String(values.bizDate),
    values: commandValues(head!, values.values as Record<string, unknown>),
    entries: Object.fromEntries(
      tables.map((entity) => [
        entity.key,
        (inputs?.[entity.key] ?? []).map((row) => ({
          id: row.id,
          values: commandValues(entity, row.values),
        })),
      ]),
    ),
  };
}

/** 提交必填独立于保存必填，暂存允许继续补齐信息。 */
export function missingSubmitField(definition: BillDefinition, command: BillCommand) {
  for (const entity of definition.entities) {
    const rows = entity.key === 'head' ? [command] : (command.entries[entity.key] ?? []);
    for (const [index, row] of rows.entries()) {
      const field = entity.fields.find(
        (item) => item.rules?.submitRequired && isEmpty(row.values[item.key]),
      );
      if (field)
        return (
          (entity.key === 'head' ? '' : entity.name + '第' + (index + 1) + '行的') +
          field.name +
          '在提交时不能为空'
        );
    }
  }
}
