import type { BillObjectDetail } from '../billObject/types';
import { ruleSources, type BillRule } from '../billRuntime/businessRules';
import { isMultiple, isReference, referenceProperties } from '../billRuntime/billValues';
import { fieldTypes } from '../billRuntime/fieldTypes';
import { selectionIds } from '../billRuntime/referenceSelection';
import { selectionIssue } from './selectionModel';
import type { BillDefinition, BillField, BillReferenceProperty } from '../billRuntime/types';

export const maxProperties = 20;
const propertyTypes: Record<string, string> = {
  TEXT: fieldTypes.TEXT,
  DATE: fieldTypes.DATE,
  DECIMAL: '小数',
  INTEGER: fieldTypes.INTEGER,
  BOOLEAN: fieldTypes.BOOLEAN,
  ENUM: fieldTypes.ENUM,
  DATETIME: '日期时间',
};

export function propertyType(type: string) {
  return Object.hasOwn(propertyTypes, type) ? propertyTypes[type] : undefined;
}

// 目录中的单头标量才可作为引用属性。名称字段存原始标识，属性路径另加前缀以区分系统字段。
export function objectFields(detail: BillObjectDetail) {
  const fields = detail.fields.filter((item) => !item.target && propertyType(item.type));
  const names = fields.filter((item) => item.type === 'TEXT');
  const properties: BillReferenceProperty[] = [
    ...(detail.masterData
      ? []
      : [
          { id: 'bizDate', name: '业务日期', type: 'DATE' },
          { id: 'billStatus', name: '单据状态', type: 'TEXT' },
        ]),
    ...fields.map(({ id, type, name }) => ({ id: 'field:' + id, type, name })),
  ];
  return { names, properties };
}

export function canReceiveProperty(field: BillField) {
  const rules = field.rules;
  return (
    ['TEXT', 'INTEGER', 'DECIMAL', 'DATE', 'DATETIME', 'BOOLEAN', 'ENUM'].includes(field.type) &&
    !rules?.hidden &&
    !rules?.readOnly &&
    !rules?.readOnlyWhen &&
    !rules?.sumFieldId
  );
}

export function compatibleProperties(target: BillField, source?: BillField) {
  if (
    !source ||
    isMultiple(source) ||
    !canReceiveProperty(target) ||
    (source.type === 'REFERENCE' && !source.target) ||
    (source.target === 'BILL' && !source.objectRef)
  )
    return [];
  return referenceProperties(source).filter(
    (item) => target.type === 'TEXT' || item.type === target.type,
  );
}

// 已发布字段在属性栏中锁定引用目标。导入方案时也不能把原有记录的标识解释为其他对象。
export function checkInstalledReferences(
  definition: BillDefinition,
  installed?: BillDefinition | null,
) {
  if (!installed) return;
  const previous = new Map(
    installed.entities.flatMap((entity) =>
      entity.fields.map((field) => [field.id, field] as const),
    ),
  );
  for (const entity of definition.entities) {
    for (const field of entity.fields) {
      const original = previous.get(field.id);
      if (
        original &&
        ((original.target === 'BILL') !== (field.target === 'BILL') ||
          original.objectRef?.objectKey !== field.objectRef?.objectKey)
      )
        return '已发布字段“' + original.name + '”不能更换引用的业务对象';
    }
  }
}

export function canFilterBy(field: BillField, attribute: string) {
  return (
    !isMultiple(field) &&
    (attribute === 'member' ? (field.target ?? field.type) === 'USER' : field.type !== 'BOOLEAN')
  );
}

/** 属性栏中排除自身及依赖它的候选项。完整的跨实体计算链在业务规则计划中统一校验。 */
export function dependentFields(fields: BillField[], fieldId: string) {
  const children = new Map<string, string[]>();
  for (const field of fields) {
    for (const source of [
      field.rules?.defaultFieldId,
      field.rules?.filter?.fieldId,
      ...selectionIds(field),
    ]) {
      if (!source) continue;
      const targets = children.get(source) ?? [];
      targets.push(field.id);
      children.set(source, targets);
    }
  }
  const excluded = new Set([fieldId]);
  for (const id of excluded) {
    for (const target of children.get(id) ?? []) excluded.add(target);
  }
  return excluded;
}

/** 停用的规则仍保留字段绑定。单字段编辑只拦截这次丢失或改变取值类型的属性，允许逐项修复旧稿。 */
export function rulePropertyIssue(
  rules: BillRule[] | null | undefined,
  fields: Map<string, BillField>,
  previous?: BillField,
) {
  for (const rule of rules ?? []) {
    for (const { fieldId, property } of ruleSources(rule)) {
      if (!property || (previous && previous.id !== fieldId)) continue;
      const prior = previous && referenceProperties(previous).find((item) => item.id === property);
      if (previous && !prior) continue;
      const field = fields.get(fieldId);
      const next =
        field &&
        !isMultiple(field) &&
        referenceProperties(field).find((item) => item.id === property);
      if (!next || (prior && next.type !== prior.type))
        return (
          '请先调整业务规则“' + rule.name + '”中使用的引用属性“' + (prior?.name ?? property) + '”'
        );
    }
  }
}

export function checkReferences(definition: BillDefinition) {
  const head = definition.entities[0]!;
  for (const owner of definition.entities) {
    const { fields } = owner;
    const scope = owner === head ? fields : [...head.fields, ...fields];
    for (const field of fields) {
      const label = '“' + field.name + '”';
      const rules = field.rules;
      if (field.target === 'BILL') {
        if (!['REFERENCE', 'MULTI_REFERENCE'].includes(field.type) || !field.objectRef)
          return '请为' + label + '选择业务对象';
        if (field.objectRef.objectKey === definition.objectKey)
          return label + '不能引用当前业务对象';
      }
      if (rules?.defaultSource === 'REFERENCE') {
        const source = scope.find((item) => item.id === rules.defaultFieldId);
        if (
          !compatibleProperties(field, source).some((item) => item.id === rules.referenceProperty)
        )
          return '请为' + label + '选择单头或同一实体的单选引用和类型匹配的引用属性';
        if (
          definition.rules?.some(
            (rule) =>
              rule.targetId === field.id &&
              rule.enabled &&
              ['LOCK', 'HIDE', 'ASSIGN'].includes(rule.action),
          )
        )
          return label + '的引用带入与计算或锁定规则冲突';
      } else if (rules?.referenceProperty != null || rules?.onlyEmpty != null)
        return '请清除' + label + '的引用属性取值';
      if (rules?.selection) {
        if (rules.filter) return label + '不能同时设置两种候选过滤';
        const issue = selectionIssue(definition, field, rules.selection);
        if (issue) return label + '的候选过滤，' + issue;
      }
      const filter = rules?.filter;
      if (!filter) continue;
      const member = filter.attribute === 'member' && (field.target ?? field.type) === 'ORG';
      if (
        !isReference(field) ||
        (member
          ? filter.operator !== 'EQ'
          : !referenceProperties(field).some((item) => item.id === filter.attribute)) ||
        !['EQ', 'CONTAINS', 'PREFIX'].includes(filter.operator)
      )
        return '请检查' + label + '的候选过滤属性和匹配方式';
      if (filter.fieldId) {
        const source = fields.find((item) => item.id === filter.fieldId);
        if (!source || !canFilterBy(source, filter.attribute) || filter.value != null)
          return '请检查' + label + '的筛选来源';
      } else if (member || !filter.value?.trim())
        return '请为' + label + '的候选过滤选择来源或填写筛选值';
    }
  }
  if (definition.rules?.length) {
    const fields = new Map(
      definition.entities.flatMap((entity) =>
        entity.fields.map((field) => [field.id, field] as const),
      ),
    );
    return rulePropertyIssue(definition.rules, fields);
  }
}
