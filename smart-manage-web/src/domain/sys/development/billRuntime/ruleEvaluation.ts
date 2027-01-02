import { evaluateFormula } from '../formula/evaluate';
import {
  belongs,
  initialReferenceValue,
  isEmpty,
  rawValue,
  referenceProperties,
} from './billValues';
import type { BillRule, RuleTest, RuleValue } from './businessRules';
import { compareField, equalFieldValues, sumValues } from './fieldRules';
import type { BillEntity, BillField, BillRow } from './types';

export type Values = Record<string, unknown>;
export type Row = Pick<BillRow, 'id' | 'clientKey' | 'parentRowId' | 'parentRowKey'> & {
  values: Values;
};
export type Store = { values: Values; entries: Record<string, Row[]> };
type Columns = Map<string, { field: BillField; entity: BillEntity }>;

/**
 * 只在本次表单快照内缓存派生值。undefined 表示尚未求出，null 才是确定的空值。
 * 同一字段的不同分录可能走不同取值分支，不能按字段 ID 把整列都判为未确定。
 */
export function ruleEvaluation(columns: Columns, steps: Map<string, BillRule[]>, store: Store) {
  const results = new Map<Values, Map<string, unknown>>();

  const entities = new Map(
    Array.from(columns.values(), ({ entity }) => [entity.id, entity] as const),
  );
  const links = Array.from(entities.values()).filter((entity) => entity.parentEntryId);
  // 表单值对象只用于定位当前行，父子之间只通过持久化 ID 或本次新增行键匹配。
  function sourceValues(entity: BillEntity, values: Values) {
    if (entity.key === 'head') return store.values;
    for (const child of links) {
      if (child.parentEntryId !== entity.id) continue;
      const row = store.entries[child.key]?.find((item) => item.values === values);
      if (row) return store.entries[entity.key]?.find((parent) => belongs(row, parent))?.values;
    }
    return values;
  }

  function read(id: string, row: Values, property?: string | null): unknown {
    const column = columns.get(id);
    if (!column || column.field.access === 'HIDDEN') return;
    const { field, entity } = column;
    const values = sourceValues(entity, row);
    if (!values) return;
    const input = values[field.key];
    if (property) {
      const selected = initialReferenceValue(input, property);
      if (selected == null) return selected;
      return referenceProperties(field).find((item) => item.id === property)?.type === 'BOOLEAN'
        ? selected === 'true'
        : selected;
    }
    const sum = field.rules?.sumFieldId;
    const assign = steps.get(id)?.find((rule) => rule.action === 'ASSIGN');
    if (!sum && !assign) {
      if (input === undefined && field.rules?.defaultFieldId) return;
      return rawValue(input) ?? null;
    }
    const cache = results.get(values) ?? new Map<string, unknown>();
    if (cache.has(id)) return cache.get(id);
    results.set(values, cache);
    const hit = assign && matches(assign, values);
    const expression: RuleValue | null | undefined = sum
      ? { kind: 'SUM', fieldId: sum }
      : hit === undefined
        ? undefined
        : hit
          ? assign?.whenTrue
          : assign?.whenFalse;
    const result = expression ? evaluate(expression, values) : undefined;
    cache.set(id, result);
    return result;
  }

  function matches(
    rule: BillRule,
    row: Values,
    results?: (boolean | undefined)[],
  ): boolean | undefined {
    function compare(test: RuleTest) {
      const left = read(test.fieldId, row, test.property);
      if (left === undefined) return;
      if (test.operator === 'EMPTY') return isEmpty(left);
      if (test.operator === 'NOT_EMPTY') return !isEmpty(left);
      const source = columns.get(test.fieldId)?.field;
      if (!source) return;
      const projected =
        test.property && referenceProperties(source).find((item) => item.id === test.property);
      const field = projected ? { ...source, type: projected.type as BillField['type'] } : source;
      const right = test.otherId ? read(test.otherId, row) : test.literal;
      if (right === undefined) return;
      if (test.operator === 'EQ' || test.operator === 'NE')
        return equalFieldValues(field, left, right) === (test.operator === 'EQ');
      if (isEmpty(left) || isEmpty(right)) return false;
      const order = compareField(field, String(left), String(right));
      return test.operator === 'GT'
        ? order > 0
        : test.operator === 'GE'
          ? order >= 0
          : test.operator === 'LT'
            ? order < 0
            : order <= 0;
    }
    if (!rule.conditions.length) return true;
    // 全部条件中一个不成立、任意条件中一个成立，都足以得出结果。
    const decisive = rule.match === 'ANY';
    let incomplete = false;
    for (const test of rule.conditions) {
      const result = compare(test);
      results?.push(result);
      if (result === decisive) return decisive;
      if (result === undefined) incomplete = true;
    }
    return incomplete ? undefined : !decisive;
  }

  function evaluate(value: RuleValue, row: Values): unknown {
    if (value.kind === 'LITERAL') return value.literal ?? null;
    if (value.kind === 'FUNCTION') {
      const args = value.arguments?.map((item) => evaluate(item, row)) ?? [];
      if (!value.key || args.includes(undefined)) return;
      return evaluateFormula(value.key, value.formula, args);
    }
    const source = columns.get(value.fieldId ?? '');
    if (!source) return;
    if (value.kind === 'FIELD') return read(source.field.id, row, value.property);
    let rows = store.entries[source.entity.key] ?? [];
    if (source.entity.parentEntryId && row !== store.values) {
      const parent = entities.get(source.entity.parentEntryId);
      const owner = parent && store.entries[parent.key]?.find((item) => item.values === row);
      if (!owner) return;
      rows = rows.filter((item) => belongs(item, owner));
    }
    if (value.kind === 'COUNT') return String(rows.length);
    if (value.kind === 'FIRST') return rows[0] ? read(source.field.id, rows[0].values) : null;
    const numbers = rows.map((item) => read(source.field.id, item.values));
    if (numbers.includes(undefined)) return;
    return sumValues(numbers, source.field.type === 'INTEGER' ? 0 : (source.field.scale ?? 2), 0);
  }

  return { read, matches };
}
