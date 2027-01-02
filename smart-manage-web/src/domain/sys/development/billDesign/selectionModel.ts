import {
  DATE_FORMAT,
  normalizeDateTimeText,
  parseBeijingTime,
} from '@/domain/common/component/beijingTime';
import { isReference, isMultiple, referenceProperties } from '../billRuntime/billValues';
import { listViewOf } from '../billRuntime/listModel';
import { selectionIds } from '../billRuntime/referenceSelection';
import type { ReferenceGroup, ReferenceTerm, ReferenceSelection } from '../billRuntime/fieldTypes';
import type { BillField, BillDefinition } from '../billRuntime/types';
import { comparisonNames, emptyComparison, ruleColumns, sourceFields } from './ruleOptions';

export const maxBranches = 16;
export const maxDepth = 4;
const maxTerms = 64;

const labels = { ...comparisonNames, CONTAINS: '包含', PREFIX: '开头为' };
type Comparison = ReferenceTerm['operator'];

/** 入口只核对可安全读取的形状与容量，具体绑定在弹框确认和预览时检查。 */
export function readableSelection(value: unknown) {
  if (value == null) return true;
  const selection = value as ReferenceSelection;
  let remaining = maxTerms;
  function valid(group: ReferenceGroup, depth = 1): boolean {
    return (
      !!group &&
      depth <= maxDepth &&
      ['ALL', 'ANY'].includes(group.match) &&
      Array.isArray(group.conditions) &&
      (remaining -= group.conditions.length) >= 0 &&
      group.conditions.every(
        (term) =>
          term &&
          typeof term.attribute === 'string' &&
          typeof term.operator === 'string' &&
          Object.hasOwn(labels, term.operator) &&
          [term.value, term.fieldId, term.property].every(
            (item) => item == null || typeof item === 'string',
          ),
      ) &&
      (group.groups == null ||
        (Array.isArray(group.groups) &&
          group.groups.length <= maxTerms &&
          group.groups.every((item) => valid(item, depth + 1)))) &&
      (group.conditions.length > 0 || !!group.groups?.length)
    );
  }
  return (
    (!!selection.base || !!selection.branches?.length) &&
    (selection.applyToList == null || typeof selection.applyToList === 'boolean') &&
    (selection.base == null || valid(selection.base)) &&
    (selection.branches == null ||
      (Array.isArray(selection.branches) &&
        selection.branches.length <= maxBranches &&
        selection.branches.every(
          (branch) =>
            branch &&
            typeof branch.name === 'string' &&
            typeof branch.enabled === 'boolean' &&
            valid(branch.when) &&
            (!!branch.thenGroup || !!branch.elseGroup) &&
            (branch.thenGroup == null || valid(branch.thenGroup)) &&
            (branch.elseGroup == null || valid(branch.elseGroup)),
        )))
  );
}

export function selectionScope(definition: BillDefinition, field: BillField) {
  const columns = ruleColumns(
    definition.entities.filter(
      (entity) => entity.key === 'head' || entity.fields.some((item) => item.id === field.id),
    ),
  ).filter((item) => item.value !== field.id && !isMultiple(item.field));
  return { columns, sources: sourceFields(columns), properties: referenceProperties(field), field };
}
type Scope = ReturnType<typeof selectionScope>;
function numeric(type: string) {
  return type === 'INTEGER' || type === 'DECIMAL';
}
export function termOptions(scope: Scope, prerequisite: boolean, term: ReferenceTerm) {
  const origin = prerequisite
    ? scope.columns.find((item) => item.value === term.attribute)?.field
    : scope.properties.find((item) => item.id === term.attribute);
  const reference = prerequisite
    ? scope.columns.find((item) => item.value === term.attribute && isReference(item.field))?.field
    : term.attribute === 'id'
      ? scope.field
      : undefined;
  const type = origin?.type ?? '';
  const comparisons = (Object.keys(labels) as Comparison[])
    .filter((operator) => {
      if (emptyComparison(operator) || operator === 'EQ' || operator === 'NE') return true;
      if (operator === 'CONTAINS' || operator === 'PREFIX') return type === 'TEXT' && !reference;
      return numeric(type) || type === 'DATE' || type === 'DATETIME';
    })
    .map((value) => ({ value, label: labels[value] }));
  const sources = scope.sources.filter((item) => {
    if (prerequisite && item.fieldId === term.attribute) return false;
    if (reference) {
      const other = scope.columns.find((column) => column.value === item.fieldId)?.field;
      return (
        (!item.property || item.property === 'id') &&
        !!other &&
        isReference(other) &&
        (reference.target ?? reference.type) === (other.target ?? other.type) &&
        reference.objectRef?.objectKey === other.objectRef?.objectKey &&
        (reference.category ?? null) === (other.category ?? null)
      );
    }
    if (item.property === 'id') return false;
    const input = item.field.type;
    return (
      input === type ||
      (numeric(type) && numeric(input)) ||
      (['ENUM', 'TEXT'].includes(type) && ['TEXT', 'ENUM'].includes(input))
    );
  });
  return { origin, reference, comparisons, sources };
}

/** 引用属性需以来源字段本身的唯一标识取值，属性列和模糊搜索均不能提供该标识。 */
export function listSelectionIssue(
  definition: BillDefinition,
  field: BillField,
  selection: ReferenceSelection,
) {
  const view = listViewOf(definition);
  const available = new Set([...view.common, ...view.advanced]);
  const ids = new Set(selectionIds({ ...field, rules: { selection } }));
  const required = ruleColumns(definition.entities).filter((item) => ids.has(item.value));
  if (
    view.separateRows &&
    required.some(({ entity }) => entity.key !== 'head' && entity.id !== view.detailId)
  )
    return '分录条件可分行匹配，无法确定同行来源，请调整列表的分录匹配方式';
  const missing = required.filter((item) => !available.has(item.value));
  if (!missing.length) return;
  const names = missing.map((item) => item.entity.name + ' / ' + item.field.name);
  return '请先将来源字段“' + names.join('”、“') + '”加入列表的常用条件或方案查询';
}

function termIssue(scope: Scope, prerequisite: boolean, term: ReferenceTerm) {
  const { origin, comparisons, sources, reference } = termOptions(scope, prerequisite, term);
  if (!origin) return prerequisite ? '请选择有效的判断字段' : '请选择公开的目标属性';
  if (!comparisons.some((item) => item.value === term.operator)) return '请调整比较方式';
  if (emptyComparison(term.operator)) {
    if (term.fieldId != null || term.property != null || term.value != null)
      return '空值判断无需比较值';
    return;
  }
  if (term.fieldId != null || term.property != null) {
    if (
      term.value != null ||
      !sources.some(
        (item) => item.fieldId === term.fieldId && item.property === (term.property ?? undefined),
      )
    )
      return '请选择类型匹配的单头或同行字段';
    return;
  }
  if (reference) return '请选择相同对象的单选引用，不能固定本地标识';
  const value = term.value;
  if (!value?.trim() || value.length > 255) return '请填写不超过 255 字的固定值';
  if (origin.type === 'BOOLEAN' && !['true', 'false'].includes(value)) return '请选择布尔值';
  if (origin.type === 'INTEGER' && !/^-?\d+$/.test(value)) return '请填写整数';
  if (origin.type === 'DECIMAL' && !/^-?\d+(\.\d+)?$/.test(value)) return '请填写十进制金额';
  if (origin.type === 'DATE' && !parseBeijingTime(value, DATE_FORMAT).isValid())
    return '请填写有效日期';
  if (origin.type === 'DATETIME' && !normalizeDateTimeText(value)) return '请填写有效日期时间';
  if (
    origin.type === 'ENUM' &&
    prerequisite &&
    !(origin as BillField).options?.some((item) => !item.disabled && item.value === value)
  )
    return '请选择可用的枚举项';
}

export function selectionIssue(
  definition: BillDefinition,
  field: BillField,
  selection: ReferenceSelection,
) {
  if (!isReference(field) || definition.masterData?.groupFieldId === field.id)
    return '该字段不能设置候选过滤';
  if (!readableSelection(selection))
    return '请补全条件组及规则分支，每项过滤最多 16 条规则、4 层分组、64 个条件';
  const scope = selectionScope(definition, field);
  function check(
    group: ReferenceGroup | null | undefined,
    path: string,
    prerequisite = false,
  ): string | undefined {
    if (!group) return;
    for (const [index, term] of group.conditions.entries()) {
      const issue = termIssue(scope, prerequisite, term);
      if (issue) return path + '第 ' + (index + 1) + ' 项，' + issue;
    }
    for (const [index, child] of (group.groups ?? []).entries()) {
      const issue = check(child, path + '第 ' + (index + 1) + ' 组 / ', prerequisite);
      if (issue) return issue;
    }
  }
  const base = check(selection.base, '基本条件 / ');
  if (base) return base;
  for (const [index, branch] of (selection.branches ?? []).entries()) {
    if (!branch.name.trim() || branch.name.length > 100)
      return '请为第 ' + (index + 1) + ' 条规则填写不超过 100 字的说明';
    const path = '规则 ' + (index + 1) + ' / ';
    const issue =
      check(branch.when, path + '前提 / ', true) ??
      check(branch.thenGroup, path + '成立 / ') ??
      check(branch.elseGroup, path + '不成立 / ');
    if (issue) return issue;
  }
  if (selection.applyToList) return listSelectionIssue(definition, field, selection);
}
