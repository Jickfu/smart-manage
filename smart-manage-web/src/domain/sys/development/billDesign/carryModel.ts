import type { BillDefinition, BillField } from '../billRuntime/types';
import { businessPlan, type BillRule } from '../billRuntime/businessRules';
import { isEmpty, isMultiple, isReference, referenceProperties } from '../billRuntime/billValues';
import { compatibleProperties } from './referenceModel';
import { designId } from './model';

export type CarryMode = 'PICK' | 'EMPTY' | 'COMPUTE';
export interface CarryRow {
  key: string;
  property: string;
  entityId: string;
  targetId: string;
  mode: CarryMode;
  ruleId?: string;
}

/** 只接管无条件的直接属性计算，带表达式、分支、停用状态的规则由动作页独立维护。 */
export function isPropertyAssignment(rule: BillRule) {
  return (
    rule.enabled &&
    rule.action === 'ASSIGN' &&
    !rule.conditions.length &&
    !rule.whenFalse &&
    rule.whenTrue?.kind === 'FIELD' &&
    !!rule.whenTrue.property
  );
}

function directRule(rule: BillRule, source: BillField) {
  return isPropertyAssignment(rule) && rule.whenTrue?.fieldId === source.id;
}

export function carryRows(definition: BillDefinition, source: BillField) {
  const rows: CarryRow[] = [];
  for (const entity of definition.entities) {
    for (const target of entity.fields) {
      const rules = target.rules;
      if (rules?.defaultSource === 'REFERENCE' && rules.defaultFieldId === source.id) {
        rows.push({
          key: target.id,
          property: rules.referenceProperty ?? '',
          entityId: entity.id,
          targetId: target.id,
          mode: rules.onlyEmpty ? 'EMPTY' : 'PICK',
        });
      }
      const rule = definition.rules?.find(
        (item) => directRule(item, source) && item.targetId === target.id,
      );
      if (rule)
        rows.push({
          key: 'rule:' + rule.id,
          ruleId: rule.id,
          property: rule.whenTrue!.property!,
          entityId: entity.id,
          targetId: target.id,
          mode: 'COMPUTE',
        });
    }
  }
  return rows;
}

export function carryEntities(definition: BillDefinition, source: BillField) {
  const owner = definition.entities.find((entity) =>
    entity.fields.some((field) => field.id === source.id),
  );
  return owner?.key === 'head' ? definition.entities : owner ? [owner] : [];
}

export function carryTargetIssue(
  definition: BillDefinition,
  source: BillField,
  row: CarryRow,
  target: BillField,
) {
  if (target.id === source.id || target.id === definition.dataPolicy?.selfField || target.access)
    return '字段不可写入';
  const settings = target.rules;
  const existing = settings?.defaultSource === 'REFERENCE' && settings.defaultFieldId === source.id;
  if (
    !existing &&
    ((settings?.defaultSource && settings.defaultSource !== 'FIXED') ||
      !isEmpty(settings?.defaultValue))
  )
    return '已有默认值';
  const property = compatibleProperties(target, source).find((item) => item.id === row.property);
  if (!property) return '字段类型不匹配或字段不可编辑';
  if (
    row.mode === 'COMPUTE' &&
    (target.type !== (property.type === 'ENUM' ? 'TEXT' : property.type) ||
      !!settings?.visibleWhen ||
      definition.sourceLockedFields?.includes(target.id))
  )
    return '持续计算要求同类型、未冻结且始终可见';
  if (
    definition.rules?.some(
      (rule) =>
        rule.targetId === target.id &&
        rule.enabled &&
        ['LOCK', 'HIDE', 'ASSIGN'].includes(rule.action) &&
        !directRule(rule, source),
    )
  )
    return '已有计算或锁定规则';
}

function clearBinding(field: BillField) {
  const rules = field.rules!;
  delete rules.defaultFieldId;
  delete rules.defaultSource;
  delete rules.referenceProperty;
  delete rules.onlyEmpty;
}

/** 来源端与接收端共用同一组默认取值和业务规则。整批校验后再替换，支持互换目标及一次撤销。 */
export function compileCarry(
  definition: BillDefinition,
  source: BillField,
  rows: CarryRow[],
): BillDefinition | string {
  if (!isReference(source) || isMultiple(source)) return '请选择单选引用';
  const entities = carryEntities(definition, source);
  const properties = referenceProperties(source);
  const used = new Set<string>();
  for (const [index, row] of rows.entries()) {
    const prefix = '第 ' + (index + 1) + ' 行，';
    if (!properties.some((property) => property.id === row.property))
      return prefix + '请选择有效的来源属性';
    const entity = entities.find((item) => item.id === row.entityId);
    const target = entity?.fields.find((item) => item.id === row.targetId);
    if (!target) return prefix + '请选择目标实体和接收字段';
    if (used.has(row.targetId)) return prefix + '接收字段“' + target.name + '”重复';
    const reason = carryTargetIssue(definition, source, row, target);
    if (reason) return prefix + target.name + '，' + reason;
    used.add(row.targetId);
  }
  const next = structuredClone(definition);
  const fields = new Map(
    next.entities.flatMap((entity) => entity.fields.map((field) => [field.id, field] as const)),
  );
  for (const target of fields.values()) {
    if (target.rules?.defaultSource === 'REFERENCE' && target.rules.defaultFieldId === source.id)
      clearBinding(target);
  }
  const old = definition.rules ?? [];
  const assignments = new Map<string, BillRule>();
  for (const row of rows) {
    const target = fields.get(row.targetId)!;
    if (row.mode === 'COMPUTE') {
      const original = old.find((rule) => rule.id === row.ruleId && directRule(rule, source));
      const id = original?.id ?? designId();
      assignments.set(id, {
        ...original,
        id,
        name: original?.name ?? (source.name + ' · ' + target.name).slice(0, 100),
        enabled: true,
        action: 'ASSIGN',
        targetId: target.id,
        match: original?.match ?? 'ALL',
        conditions: [],
        whenTrue: { kind: 'FIELD', fieldId: source.id, property: row.property },
      });
    } else {
      target.rules = {
        ...target.rules,
        defaultSource: 'REFERENCE',
        defaultFieldId: source.id,
        referenceProperty: row.property,
        defaultValue: undefined,
        onlyEmpty: row.mode === 'EMPTY' || undefined,
      };
    }
  }
  const rules = old.flatMap((rule) => {
    if (!directRule(rule, source)) return [rule];
    const replacement = assignments.get(rule.id);
    assignments.delete(rule.id);
    return replacement ? [replacement] : [];
  });
  rules.push(...assignments.values());
  if (rules.length > 64) return '业务规则最多 64 条';
  next.rules = rules.length ? rules : undefined;
  return businessPlan(next).error ?? next;
}
