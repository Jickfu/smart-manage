import { hashKey } from '@tanstack/react-query';
import type { BillObjectDetail, BillObjectField } from '../billObject/types';
import { typeNames } from './mappingModel';
import type { Endpoint, Rule } from './types';

export interface Design {
  source: BillObjectDetail;
  target: BillObjectDetail;
  rule: Rule;
}

function endpoint({ objectKey, version }: BillObjectDetail): Endpoint {
  return { objectKey, version };
}

/** 规则只按稳定标识重绑。目标端已删除的字段没有编辑入口，清除前由版本差异弹框确认。 */
export function designFor(
  source: BillObjectDetail,
  target: BillObjectDetail,
  previous?: Rule,
): Design {
  const entries: Rule['entries'] = target.entries.map(
    (entry) =>
      previous?.entries.find((item) => item.targetEntryId === entry.id) ?? {
        targetEntryId: entry.id,
        mode: 'EMPTY',
      },
  );
  const mappings: Rule['mappings'] = [];
  for (const item of previous?.mappings ?? []) {
    const { scope, fieldId } = item.target;
    const fields =
      scope === 'head' ? target.fields : target.entries.find((entry) => entry.id === scope)?.fields;
    const field = fields?.find((candidate) => candidate.id === fieldId);
    if (!field) continue;
    // 计数没有空值且不展示空值策略。重绑后不再提供默认值时，移除对旧默认值的依赖。
    if (
      item.aggregate?.mode === 'COUNT' &&
      item.onNull === 'OMIT' &&
      field.required &&
      !field.defaulted
    )
      mappings.push({ ...item, onNull: 'ERROR' });
    else mappings.push(item);
  }
  return {
    source,
    target,
    rule: {
      schemaVersion: 1,
      bizDate: { kind: 'PARAMETER', key: 'businessDate' },
      plugins: [],
      allowRepeat: false,
      writebacks: [],
      // 反写配置可在独立面板重选，升级时保留失效标识，避免悄悄改变已配置的累计行为。
      ...previous,
      source: endpoint(source),
      target: endpoint(target),
      entries,
      mappings,
    },
  };
}

function fieldText(field: BillObjectField) {
  return [
    field.name + '（' + field.key + '）',
    typeNames[field.type] ?? field.type,
    field.maxLength != null ? '长度 ' + field.maxLength : null,
    field.precision != null ? '精度 ' + field.precision + ' / ' + field.scale : null,
    field.required ? '必填' : '选填',
    field.writable ? '可写' : '只读',
    field.accumulator ? '允许累计反写' : null,
    field.defaulted ? '有默认值' : null,
    field.target,
    field.category,
    field.filterFieldId ? '过滤依赖 ' + field.filterFieldId : null,
    field.objectRef && field.objectRef.objectKey + ' V' + field.objectRef.version,
    field.objectRef?.nameFieldId ? '名称字段 ' + field.objectRef.nameFieldId : null,
    field.referenceProperties.join('、'),
    field.objectRef?.properties.map((item) => item.name + ' ' + item.type).join('、'),
    field.options
      .map((item) => item.label + '（' + item.value + '）' + (item.disabled ? '已停用' : ''))
      .join('、'),
  ]
    .filter(Boolean)
    .join(' · ');
}

function schemaRows(object: BillObjectDetail) {
  const rows = new Map<string, { fingerprint: string; text: string }>();
  function addFields(scope: string, fields: BillObjectField[]) {
    for (const field of fields)
      rows.set(scope + '.' + field.id, {
        fingerprint: hashKey([{ ...field, accumulator: !!field.accumulator }]),
        text: fieldText(field),
      });
  }
  addFields('head', object.fields);
  for (const entry of object.entries) {
    const text = entry.name + '（' + entry.key + '）';
    rows.set(entry.id, { fingerprint: text, text });
    addFields(entry.id, entry.fields);
  }
  return rows;
}

export function schemaChanges(
  label: string,
  previous: BillObjectDetail,
  current: BillObjectDetail,
) {
  const before = schemaRows(previous);
  const after = schemaRows(current);
  return [...new Set([...before.keys(), ...after.keys()])]
    .filter((key) => before.get(key)?.fingerprint !== after.get(key)?.fingerprint)
    .map((key) => ({
      key: label + ':' + key,
      side: label,
      field: key,
      before: before.get(key)?.text ?? '未定义',
      after: after.get(key)?.text ?? '已移除',
    }));
}
