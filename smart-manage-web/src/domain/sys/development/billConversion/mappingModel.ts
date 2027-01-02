import type { BillObjectDetail, BillObjectField } from '../billObject/types';
import { baseReferenceProperties, fieldTypes } from '../billRuntime/fieldTypes';
import type { Entry, Mapping, Rule, Value } from './types';

export type FieldSpec = Pick<BillObjectField, 'type'> & Partial<BillObjectField>;
export const typeNames: Record<string, string> = {
  ...fieldTypes,

  DECIMAL: '小数',
};
export type SourceRow = {
  key: string;
  scope: string;
  path: string;
  code: string;
  entity: string;
  type: string;
  spec: FieldSpec;
  value: Value;
};
const headers = [
  ['number', '单据编号', 'TEXT'],
  ['bizDate', '业务日期', 'DATE'],
  ['billStatus', '单据状态', 'TEXT'],
  ['id', '单据标识', 'TEXT'],
] as const;
export function sourceRows(source: BillObjectDetail, entryId?: string): SourceRow[] {
  const choices: SourceRow[] = headers.map(([key, path, type]) => ({
    key: 'header.' + key,
    scope: 'header',
    path: '源单摘要 / ' + path,
    code: key,
    entity: '源单摘要',
    type,
    spec: { type },
    value: { kind: 'HEADER', key },
  }));
  function append(scope: string, entity: string, fields: BillObjectField[]) {
    for (const field of fields) {
      const value: Value = { kind: 'FIELD', scope, fieldId: field.id };
      const path = entity + ' / ' + field.name;
      const key = scope + '.' + field.id;
      choices.push({
        scope,
        entity,
        key,
        path,
        code: field.key,
        type: field.type,
        spec: field,
        value,
      });
      if (field.type === 'MULTI_REFERENCE') continue;
      const properties = [...baseReferenceProperties, ...(field.objectRef?.properties ?? [])];
      for (const property of properties) {
        if (!field.referenceProperties.includes(property.id)) continue;
        choices.push({
          scope,
          entity,
          key: key + '.' + property.id,
          path: path + ' / ' + property.name,
          code: field.key + '.' + property.id,
          type: property.type,
          spec: { type: property.type },
          value: { ...value, propertyId: property.id },
        });
      }
    }
  }
  append('head', '单据头', source.fields);
  const entry = source.entries.find((item) => item.id === entryId);
  if (entry?.parentEntryId) {
    const parent = source.entries.find((item) => item.id === entry.parentEntryId);
    if (parent) append(parent.id, parent.name + '（父行）', parent.fields);
  }
  if (entry) append(entry.id, entry.name, entry.fields);
  return choices;
}
export function selectedRow(rows: SourceRow[], value?: Value) {
  return rows.find((item) =>
    value?.kind === 'HEADER'
      ? item.value.kind === 'HEADER' && item.value.key === value.key
      : value?.kind === 'FIELD' &&
        item.value.kind === 'FIELD' &&
        item.value.scope === value.scope &&
        item.value.fieldId === value.fieldId &&
        (item.value.propertyId ?? null) === (value.propertyId ?? null),
  );
}
export function compatible(source: FieldSpec, target: FieldSpec) {
  if (source.target || target.target) {
    return (
      source.target === target.target &&
      (source.type === 'MULTI_REFERENCE') === (target.type === 'MULTI_REFERENCE') &&
      (source.category ?? null) === (target.category ?? null) &&
      source.objectRef?.objectKey === target.objectRef?.objectKey
    );
  }
  if (source.type === 'INTEGER' && target.type === 'DECIMAL') return true;
  if (source.type !== target.type) return false;
  if (source.type.endsWith('ENUM') && target.options)
    return (
      source.options?.every(
        (option) =>
          option.disabled ||
          target.options?.some((item) => !item.disabled && option.value === item.value),
      ) ?? true
    );
  return true;
}
export function suggested(
  rows: SourceRow[],
  scope: string,
  fields: BillObjectField[],
  mappings: Mapping[],
  entryId?: string,
) {
  const result: Mapping[] = [];
  for (const field of fields) {
    if (
      !field.writable ||
      mappings.some((item) => item.target.scope === scope && item.target.fieldId === field.id)
    )
      continue;
    const match = rows.find(
      (item) =>
        item.scope === (scope === 'head' ? 'head' : entryId) &&
        !item.value.propertyId &&
        item.code === field.key &&
        item.type === field.type &&
        compatible(item.spec, field),
    );
    if (match)
      result.push({
        target: { scope, fieldId: field.id },
        value: match.value,
        onNull: field.required && !field.defaulted ? 'ERROR' : 'OMIT',
      });
  }
  return result;
}

export function controlsQuantity(entry: Entry) {
  return !!(entry.sourceQuantityFieldId || entry.targetQuantityFieldId);
}

export function clearQuantity(entry: Entry): Entry {
  if (!controlsQuantity(entry)) return entry;
  return { ...entry, sourceQuantityFieldId: undefined, targetQuantityFieldId: undefined };
}

/** 数量控制只引用已有的同型直接映射。不能把函数结果、引用属性或另一分录的同名字段当作来源。 */
export function quantityPairs(
  entry: Entry,
  rule: Rule,
  source: BillObjectDetail,
  target: BillObjectDetail,
) {
  const from = source.entries.find((item) => item.id === entry.sourceEntryId);
  const to = target.entries.find((item) => item.id === entry.targetEntryId);
  if (entry.mode !== 'EACH' || !from || !to) return [];
  return rule.mappings.flatMap((mapping) => {
    const { value } = mapping;
    if (
      mapping.target.scope !== to.id ||
      mapping.aggregate ||
      value?.kind !== 'FIELD' ||
      value.scope !== from.id ||
      value.propertyId
    )
      return [];
    const input = from.fields.find((field) => field.id === value.fieldId);
    const output = to.fields.find((field) => field.id === mapping.target.fieldId);
    if (
      !input ||
      !output?.writable ||
      input.type !== output.type ||
      (input.type !== 'INTEGER' && input.type !== 'DECIMAL') ||
      (input.type === 'DECIMAL' &&
        (input.precision == null ||
          output.precision == null ||
          input.scale == null ||
          input.scale !== output.scale))
    )
      return [];
    return [
      {
        source: input.id,
        value: output.id,
        label: input.name + '（' + input.key + '） → ' + output.name + '（' + output.key + '）',
      },
    ];
  });
}

function readsIdentity(value: Value): boolean {
  return (
    value.propertyId === 'id' ||
    (value.kind === 'HEADER' && value.key === 'id') ||
    !!value.arguments?.some(readsIdentity)
  );
}
export function allowedOperators(row?: Pick<SourceRow, 'value' | 'spec' | 'type'>) {
  const empty = ['EMPTY', 'NOT_EMPTY'];
  if (!row) return ['EQ', ...empty];
  if (row.spec.target || readsIdentity(row.value)) return empty;
  if (row.type === 'MULTI_ENUM') return ['CONTAINS', ...empty];
  const extra = ['DECIMAL', 'INTEGER', 'DATE', 'DATETIME'].includes(row.type)
    ? ['GT', 'GE', 'LT', 'LE']
    : row.type === 'TEXT'
      ? ['CONTAINS']
      : [];
  return ['EQ', 'NE', ...extra, ...empty];
}
