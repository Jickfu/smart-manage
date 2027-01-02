import { serviceFields } from './commands';
import { checkCommands } from './commands';
import { businessPlan, ruleInputs } from '../billRuntime/businessRules';
import { selectionSources } from '../billRuntime/referenceTerms';
import { selectionIssue } from './selectionModel';
import {
  isEmpty,
  isEnum,
  isMultiple,
  isReference,
  referenceProperties,
} from '../billRuntime/billValues';
import { canSort, isNumeric, listSources } from '../billRuntime/listModel';
import type { BillControl, BillDefinition, BillField } from '../billRuntime/types';
import {
  acceptsDraftValue,
  canBindField,
  canCopyValue,
  canDefaultFrom,
  enabledCodes,
  fieldDependencies,
  sameKind,
} from './designOptions';
import { aggregates, columnFormats } from './listDesignModel';
import { defaults, designIndex, type Change } from './model';
import {
  canFilterBy,
  canReceiveProperty,
  compatibleProperties,
  rulePropertyIssue,
} from './referenceModel';
import type { DesignCatalog } from './types';

function sameReference(before: BillField, field: BillField) {
  return (
    isReference(field) &&
    (before.target ?? before.type) === (field.target ?? field.type) &&
    before.objectRef?.objectKey === field.objectRef?.objectKey &&
    (before.category ?? null) === (field.category ?? null)
  );
}

/** 枚举单选和多选共用选项，引用的选择数量与引用对象分开处理。 */
function changeKind(before: BillField, field: BillField, control: BillControl, reset: string[]) {
  if (before.type !== field.type) {
    if (before.type === 'TEXT' && (before.maxLength ?? 255) !== 255) reset.push('文本最大长度');
    if (before.type === 'DECIMAL' && ((before.precision ?? 16) !== 16 || (before.scale ?? 2) !== 2))
      reset.push('金额精度');
    Object.assign(field, defaults(field.type));
    if (['REFERENCE', 'MULTI_REFERENCE'].includes(field.type)) {
      if (before.type === 'USER' || before.type === 'ORG' || before.type === 'BASIC')
        field.target = before.type;
    } else delete field.target;
    if (!isEnum(field)) {
      if (before.options?.length) reset.push('枚举项');
      delete field.options;
    }
    if (control.multiline) reset.push('多行文本');
    delete control.multiline;
    const input = control.input;
    if (input) {
      // 提示、前后缀等仍适用的展示设置继续保留。
      const numeric = isNumeric(field);
      const compatible = {
        help: input.help,
        prefix: numeric || field.type === 'TEXT' ? input.prefix : undefined,
        suffix: numeric || field.type === 'TEXT' ? input.suffix : undefined,
        groupDigits: numeric ? input.groupDigits : undefined,
        step:
          numeric && (field.type === 'DECIMAL' || !input.step?.includes('.'))
            ? input.step
            : undefined,
        presentation: isEnum(before) && isEnum(field) ? input.presentation : undefined,
      };
      if (
        Object.entries(input).some(
          ([key, value]) => !isEmpty(value) && isEmpty(compatible[key as keyof typeof compatible]),
        )
      )
        reset.push('不适用的输入样式');
      control.input = compatible;
    }
  }
  if ((field.target ?? field.type) !== 'BASIC') delete field.category;
  if (field.target !== 'BILL') delete field.objectRef;
  if (before.objectRef && before.objectRef.objectKey !== field.objectRef?.objectKey)
    reset.push('业务对象与引用属性');
  const rules = field.rules;
  if (!rules) return;
  if (!isReference(field)) {
    if (rules.display) reset.push('引用显示方式');
    delete rules.display;
  }
  if ((rules.filter || rules.selection) && !sameReference(before, field))
    return '请先清除该字段的候选过滤';
  if (rules.sumFieldId) return '请先解除该字段的分录合计';
  if (rules.minFieldId || rules.maxFieldId || !isEmpty(rules.min) || !isEmpty(rules.max))
    return '请先调整该字段的上下限';
  if (
    !isEmpty(rules.minLength) ||
    (!isMultiple(field) && (!isEmpty(rules.minCount) || !isEmpty(rules.maxCount)))
  )
    return '请先清除该字段的长度或选择数量限制';
  const keepDefault = sameReference(before, field) && isMultiple(before) === isMultiple(field);
  if (
    rules.defaultFieldId ||
    rules.defaultSource === 'FIELD' ||
    (!keepDefault &&
      (!isEmpty(rules.defaultValue) || (rules.defaultSource && rules.defaultSource !== 'FIXED')))
  )
    return '请先清除该字段的默认值或更改默认来源';
  if (isEmpty(rules.defaultValue)) delete rules.defaultValue;
}

function checkRules(
  fields: Map<string, BillField>,
  field: BillField,
  changed: boolean,
  removed: Set<string>,
  restored: Set<string>,
) {
  const initial = field.rules?.defaultValue;
  if (
    (Array.isArray(initial) ? initial : [initial]).some(
      (value) => typeof value === 'string' && removed.has(value),
    )
  )
    return '请先清除默认值中使用的枚举项';
  const source = field.rules?.defaultFieldId && fields.get(field.rules.defaultFieldId);
  if (
    removed.size &&
    source &&
    field.rules?.defaultSource === 'FIELD' &&
    !canDefaultFrom(field, source, removed)
  )
    return '默认来源“' + source.name + '”仍可选择该编码，请先调整来源字段或解除默认值绑定';
  for (const target of fields.values()) {
    if (!target.rules || target === field) continue;
    if (
      target.rules.defaultSource === 'FIELD' &&
      target.rules.defaultFieldId === field.id &&
      restored.size &&
      !canDefaultFrom(target, field, restored)
    )
      return '请先为“' + target.name + '”启用相应枚举项或解除默认值绑定';
    for (const dependency of fieldDependencies(target)) {
      // 条件组由选择模型按真实类型和属性路径核对，不能当成普通的同行默认值。
      if ('selection' in dependency) continue;
      const { id, label, condition, filter } = dependency;
      if (id !== field.id) continue;
      if (condition) {
        // 空值判断不依赖来源字段的数据类型。
        if (['EMPTY', 'NOT_EMPTY'].includes(condition.operator)) continue;
        if (!changed && !(typeof condition.value === 'string' && removed.has(condition.value)))
          continue;
      } else if (filter) {
        if (canFilterBy(field, filter.attribute)) continue;
      } else if (
        target.rules.defaultSource === 'REFERENCE' &&
        target.rules.defaultFieldId === field.id
      ) {
        const property = target.rules.referenceProperty;
        if (compatibleProperties(target, field).some((item) => !property || item.id === property))
          continue;
        return '请先调整“' + target.name + '”的引用属性取值';
      } else if (sameKind(target, field)) continue;
      return '请先调整“' + target.name + '”的' + label;
    }
  }
}

function updateList(
  definition: BillDefinition,
  before: BillField,
  field: BillField,
  removed: Set<string>,
) {
  const view = definition.listView;
  if (!view) return;
  if (view.quick.includes(field.id) && field.type !== 'TEXT')
    return '请先将该字段从列表的快捷搜索中移除';
  for (const [filters, label] of [
    [view.fixedFilters, '固定条件'],
    [view.defaultFilters, '默认条件'],
  ] as const) {
    for (const item of filters) {
      if (item.path !== field.id) continue;
      // 数值筛选不依赖列精度。切换引用对象时不能把旧对象的 ID 解释成新对象的 ID。
      const compatible =
        sameKind(before, field) ||
        (isNumeric(before) && isNumeric(field)) ||
        (item.operator === 'IN' &&
          (sameReference(before, field) || (isEnum(before) && isEnum(field))));
      if (!compatible || item.values.some((value) => removed.has(value)))
        return '请先调整列表中该字段的' + label;
    }
  }
  const sources = listSources(definition);
  for (const column of view.columns) {
    if (column.path.split('.')[0] !== field.id) continue;
    const source = sources.get(column.path);
    if (!source)
      return column.path.endsWith('.name') || column.path.endsWith('.number')
        ? '请先移除列表中该引用的名称或编码列'
        : '请先移除列表中使用该引用属性的列';
    if (column.aggregate && !aggregates(source).some((option) => option.value === column.aggregate))
      return '请先调整列表中该列的分录取值方式';
    if (column.format && !columnFormats(source)?.[column.format])
      return '请先清除列表中该列的显示格式';
    if (!canSort(field)) {
      if (view.sortId === column.id) return '请先取消列表中该列的默认排序';
      column.sortable = false;
    }
    if (isReference(field)) column.filterable = false;
  }
}

function checkPlugins(
  definition: BillDefinition,
  fields: Map<string, BillField>,
  field: BillField,
  catalog: DesignCatalog,
) {
  if (
    definition.commands?.some(
      (command) =>
        command.enabledWhen?.fieldId === field.id ||
        [...Object.values(command.bindings ?? {}), ...serviceFields(command)].includes(field.id),
    )
  ) {
    const warning = checkCommands(definition, catalog);
    if (warning) return warning;
  }
  for (const binding of definition.plugins) {
    if (
      binding.triggerId === field.id &&
      binding.event.endsWith('Reference') &&
      !isReference(field)
    )
      return '请先移除该字段的引用选择事件';
    if (!Object.values(binding.bindings).includes(field.id)) continue;
    const plugin = catalog.plugins.find((item) => item.key === binding.key);
    const warning = '请先调整插件“' + (plugin?.name ?? binding.key) + '”的字段绑定';
    for (const [key, id] of Object.entries(binding.bindings)) {
      if (id !== field.id) continue;
      if (
        !canBindField(definition, binding, key, field) ||
        !plugin?.parameters.find((item) => item.key === key)?.types.includes(field.type)
      )
        return warning;
    }
    if (['copyValue', 'copyEmpty'].includes(binding.key)) {
      const source = binding.bindings.source && fields.get(binding.bindings.source);
      const target = binding.bindings.target && fields.get(binding.bindings.target);
      if (source && target && !canCopyValue(source, target)) return warning;
    }
  }
}

/** 在同一设计副本中更新字段、控件和列表。遇到业务依赖时丢弃副本，不产生半次修改和撤销记录。 */
export function changeField(
  definition: BillDefinition,
  controlId: string,
  patch: Partial<BillField>,
  catalog: DesignCatalog,
): (Change & { reset: string[] }) | string {
  const next = structuredClone(definition);
  const { fields, controls } = designIndex(next);
  const control = controls.get(controlId);
  const field = control?.fieldId && fields.get(control.fieldId);
  if (!control || !field) return '请选择字段控件';
  const before = { ...field };
  Object.assign(field, patch);
  if (definition.dataPolicy?.selfField === field.id && field.type !== 'USER')
    return '请先调整权限控制中的本人判定字段';
  const changed = !sameKind(before, field);
  const reset: string[] = [];
  if (changed) {
    const error = changeKind(before, field, control, reset);
    if (error) return error;
  }
  if (definition.sourceLockedFields?.includes(field.id) && !acceptsDraftValue(field))
    return '请先解除该字段的下推保护';
  if (patch.rules) {
    // 规则与引用使用相同的依赖检查。允许逐项修复已有问题的草稿。
    const issue = businessPlan(next).error;
    if (issue && issue !== businessPlan(definition).error) return issue;
    if (patch.rules.defaultSource === 'REFERENCE' && !canReceiveProperty(field))
      return '请选择可编辑的标量字段带出引用属性';
  }
  if (
    'objectRef' in patch &&
    field.rules?.filter &&
    !referenceProperties(field).some((item) => item.id === field.rules?.filter?.attribute)
  )
    return '请先调整使用该引用属性的候选过滤';
  if (
    changed &&
    next.rules?.some((rule) => rule.targetId === field.id || ruleInputs(rule).has(field.id))
  )
    return '请先调整业务规则中的字段绑定';
  if ('objectRef' in patch) {
    const issue = rulePropertyIssue(next.rules, fields, before);
    if (issue) return issue;
  }
  if (changed || patch.options || 'objectRef' in patch) {
    for (const dependent of fields.values()) {
      const selection = dependent.rules?.selection;
      if (
        !selection ||
        (field.id !== dependent.id &&
          !selectionSources(selection).some((source) => source.fieldId === field.id))
      )
        continue;
      const issue = selectionIssue(next, dependent, selection);
      if (issue) {
        const previous = definition.entities
          .flatMap((entity) => entity.fields)
          .find((item) => item.id === dependent.id)!;
        if (!selectionIssue(definition, previous, selection))
          return '请先调整“' + dependent.name + '”的候选过滤，' + issue;
      }
    }
    const active = enabledCodes(field);
    const removed = new Set([...enabledCodes(before)].filter((code) => !active.has(code)));
    // 新增及改码会逐字符输入，未完成的编码可作为草稿保存，恢复已有选项则当场校验。
    const restored = new Set(
      field.options
        ?.filter((item, index) => {
          const previous = before.options?.[index];
          return previous?.disabled && !item.disabled && previous.value === item.value;
        })
        .map((item) => item.value),
    );
    const error =
      checkRules(fields, field, changed, removed, restored) ??
      updateList(next, before, field, removed);
    if (error) return error;
  }
  if (
    changed ||
    patch.options ||
    patch.rules?.hidden ||
    patch.rules?.readOnly ||
    patch.rules?.sumFieldId
  ) {
    const error = checkPlugins(next, fields, field, catalog);
    if (error) return error;
  }
  return { definition: next, selected: controlId, reset };
}
