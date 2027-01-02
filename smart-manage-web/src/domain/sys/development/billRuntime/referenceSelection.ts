import type { BillDefinition, BillEntity, BillField, BillOption } from './types';
import type { ReferenceGroup, ReferenceTerm } from './fieldTypes';
import { isEmpty, rawValue, referenceValue } from './billValues';
import { compareField } from './fieldRules';
import { selectionSources } from './referenceTerms';

type Inputs = Record<string, unknown>;

/** 发布页面只拿到依赖字段。预览保留本地引用样例，发到服务端时只提供来源标识。 */
export function selectionIds(field: BillField) {
  const inputs = field.rules?.selectionInputs;
  if (inputs) return Object.keys(inputs);
  const selection = field.rules?.selection;
  if (!selection) return [];
  const active = { ...selection, branches: selection.branches?.filter((branch) => branch.enabled) };
  return [...new Set(selectionSources(active).map((item) => item.fieldId))];
}

/** 基本条件的依赖必填，分支只在命中后检查。列表没有隐含当前行，所有来源都须有唯一值。 */
export function missingSelectionInput(field: BillField, values: unknown, list: boolean) {
  const rules = field.rules;
  if (list && !(rules?.selectionForList || rules?.selection?.applyToList)) return;
  const required = list
    ? selectionIds(field)
    : rules?.selectionInputs
      ? Object.keys(rules.selectionInputs).filter((id) => rules.selectionInputs?.[id])
      : selectionSources({ base: rules?.selection?.base }).map((source) => source.fieldId);
  const inputs = values as Inputs | undefined;
  return required.find((id) => isEmpty(inputs?.[id]));
}

export function selectionContext(
  definition: BillDefinition,
  entity: BillEntity,
  field: BillField,
  head: Inputs,
  row: Inputs,
  preview: boolean,
) {
  const inputs: Inputs = {};
  for (const id of selectionIds(field)) {
    const local = entity.fields.find((item) => item.id === id);
    const source = local ?? definition.entities[0]?.fields.find((item) => item.id === id);
    if (!source || source.access === 'HIDDEN') continue;
    const value = (local ? row : head)[source.key];
    inputs[id] = preview ? value : (rawValue(value) ?? null);
  }
  return inputs;
}

function compare(type: BillField['type'], term: ReferenceTerm, left: unknown, right: unknown) {
  if (term.operator === 'EMPTY') return isEmpty(left);
  if (term.operator === 'NOT_EMPTY') return !isEmpty(left);
  if (isEmpty(left) || isEmpty(right)) return false;
  const actual = String(left);
  const expected = String(right);
  if (term.operator === 'PREFIX') return actual.startsWith(expected);
  if (term.operator === 'CONTAINS') return actual.includes(expected);
  const delta = ['DECIMAL', 'INTEGER', 'DATE', 'DATETIME'].includes(type)
    ? compareField({ type }, actual, expected)
    : actual === expected
      ? 0
      : 1;
  switch (term.operator) {
    case 'EQ':
      return delta === 0;
    case 'NE':
      return delta !== 0;
    case 'GT':
      return delta > 0;
    case 'GE':
      return delta >= 0;
    case 'LT':
      return delta < 0;
    case 'LE':
      return delta <= 0;
  }
}

/** 设计预览只检查本地样例，真实候选和写入资格由服务端独立核对。 */
export function matchesSelection(
  field: BillField,
  option: BillOption,
  definition: BillDefinition,
  context: Inputs,
  trace?: string[],
) {
  const selection = field.rules?.selection;
  if (!selection) return true;
  const fields = definition.entities.flatMap((entity) => entity.fields);
  let missing = false;
  function matches(group: ReferenceGroup, precondition = false): boolean {
    const checks = group.conditions.map((term) => {
      const value = term.fieldId ? context[term.fieldId] : term.value;
      const expected = term.property ? referenceValue(value, term.property) : rawValue(value);
      if (term.fieldId && isEmpty(expected)) {
        missing = true;
        trace?.push(
          '请先填写' + (fields.find((source) => source.id === term.fieldId)?.name ?? term.fieldId),
        );
        return false;
      }
      const actual = precondition
        ? rawValue(context[term.attribute])
        : referenceValue(option, term.attribute);
      const type = precondition
        ? fields.find((source) => source.id === term.attribute)?.type
        : field.objectRef?.properties.find((property) => property.id === term.attribute)?.type;
      return compare((type ?? 'TEXT') as BillField['type'], term, actual, expected);
    });
    const results = [
      ...checks,
      ...(group.groups ?? []).map((child) => matches(child, precondition)),
    ];
    return group.match === 'ANY' ? results.some(Boolean) : results.every(Boolean);
  }
  let accepted = !selection.base || matches(selection.base);
  for (const branch of selection.branches ?? []) {
    if (!branch.enabled) continue;
    const success = matches(branch.when, true);
    const group = success ? branch.thenGroup : branch.elseGroup;
    trace?.push(
      branch.name + ' · ' + (success ? '成立' : '不成立') + (group ? '' : '，未追加条件'),
    );
    if (group && !matches(group)) accepted = false;
  }
  return accepted && !missing;
}
