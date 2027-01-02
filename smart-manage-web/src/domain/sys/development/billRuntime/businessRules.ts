import { selectionIds } from './referenceSelection';
import { isFormulaDefinition, type FormulaDefinition } from '../formula/types';
import type { BillDefinition, BillEntity, BillField } from './types';
import type { FormAccess } from './billFormRules';
import { isEmpty } from './billValues';
import { equalFieldValues, fieldState } from './fieldRules';
import { ruleEvaluation, type Values, type Row, type Store } from './ruleEvaluation';

type Scalar = string | boolean | null;
export interface RuleValue {
  kind: 'FIELD' | 'LITERAL' | 'SUM' | 'FIRST' | 'COUNT' | 'FUNCTION';
  fieldId?: string | null;
  property?: string | null;
  literal?: Scalar;
  key?: string | null;
  formula?: FormulaDefinition | null;
  arguments?: RuleValue[] | null;
}
export interface RuleTest {
  fieldId: string;
  property?: string | null;
  operator: 'EQ' | 'NE' | 'GT' | 'GE' | 'LT' | 'LE' | 'EMPTY' | 'NOT_EMPTY';
  otherId?: string | null;
  literal?: Scalar;
}
export interface BillRule {
  id: string;
  name: string;
  enabled: boolean;
  targetId: string;
  action: 'ASSIGN' | 'CHECK' | 'REQUIRED' | 'LOCK' | 'HIDE';
  stage?: 'SAVE' | 'SUBMIT' | null;
  match: 'ALL' | 'ANY';
  conditions: RuleTest[];
  whenTrue?: RuleValue | null;
  whenFalse?: RuleValue | null;
  message?: string | null;
}

export function readableBusinessRules(value: unknown) {
  if (value == null) return true;
  let nodes = 0;
  const scalar = (item: unknown) =>
    item == null || typeof item === 'boolean' || typeof item === 'string';
  const readable = (item: RuleValue, depth: number): boolean =>
    !!item &&
    ++nodes <= 512 &&
    depth <= 6 &&
    ['FIELD', 'LITERAL', 'SUM', 'FIRST', 'COUNT', 'FUNCTION'].includes(item.kind) &&
    scalar(item.literal) &&
    (item.property == null || typeof item.property === 'string') &&
    (item.formula == null || isFormulaDefinition(item.formula)) &&
    (item.fieldId == null || typeof item.fieldId === 'string') &&
    (item.key == null || typeof item.key === 'string') &&
    (item.arguments == null ||
      (Array.isArray(item.arguments) &&
        item.arguments.every((child) => readable(child, depth + 1))));
  return (
    Array.isArray(value) &&
    value.length <= 64 &&
    value.every(
      (rule: BillRule) =>
        rule &&
        typeof rule.id === 'string' &&
        typeof rule.enabled === 'boolean' &&
        typeof rule.name === 'string' &&
        typeof rule.targetId === 'string' &&
        ['ASSIGN', 'CHECK', 'REQUIRED', 'LOCK', 'HIDE'].includes(rule.action) &&
        ['ALL', 'ANY'].includes(rule.match) &&
        (rule.stage == null || ['SAVE', 'SUBMIT'].includes(rule.stage)) &&
        (rule.message == null || typeof rule.message === 'string') &&
        Array.isArray(rule.conditions) &&
        rule.conditions.length <= 20 &&
        rule.conditions.every(
          (test) =>
            test &&
            typeof test.fieldId === 'string' &&
            (test.property == null || typeof test.property === 'string') &&
            ['EQ', 'NE', 'GT', 'GE', 'LT', 'LE', 'EMPTY', 'NOT_EMPTY'].includes(test.operator) &&
            (test.otherId == null || typeof test.otherId === 'string') &&
            scalar(test.literal),
        ) &&
        (rule.whenTrue == null || readable(rule.whenTrue, 0)) &&
        (rule.whenFalse == null || readable(rule.whenFalse, 0)),
    )
  );
}

/** 字段依赖和属性依赖遍历同一组判断、取值分支及嵌套函数参数。 */
export function ruleSources(rule: BillRule) {
  const sources: Pick<RuleTest, 'fieldId' | 'property'>[] = [];
  function collect(value?: RuleValue | null) {
    if (value?.fieldId) sources.push({ fieldId: value.fieldId, property: value.property });
    value?.arguments?.forEach(collect);
  }
  rule.conditions.forEach((test) => {
    sources.push({ fieldId: test.fieldId, property: test.property });
    if (test.otherId) sources.push({ fieldId: test.otherId });
  });
  collect(rule.whenTrue);
  collect(rule.whenFalse);
  return sources;
}

export function ruleInputs(rule: BillRule) {
  return new Set(ruleSources(rule).map((source) => source.fieldId));
}

function columnIndex(definition: BillDefinition) {
  return new Map(
    definition.entities.flatMap((entity) =>
      entity.fields.map((field) => [field.id, { field, entity }] as const),
    ),
  );
}
/** 预览和运行页都按当前行判断。未确定的条件不改变控件可编辑性，也不在本地阻止提交。 */
export function fieldRuleState(definition: BillDefinition, field: BillField) {
  if (!definition.rules?.some((rule) => rule.enabled)) return;
  const rules = definition.rules.filter((rule) => rule.enabled && rule.targetId === field.id);
  if (!rules.length && !field.rules) return;
  const { columns, steps } = businessPlan(definition);
  const target = columns?.get(field.id);
  if (!columns || !steps || !target) return;
  const calculated = rules.some((rule) => rule.action === 'ASSIGN');
  return (head: Values, row: Values, entries: Store['entries'] = {}) => {
    const scope = ruleEvaluation(columns, steps, { values: head, entries });
    const base = fieldState(field, target.entity, row, (id) => scope.read(id, row) === undefined);
    const active = rules.filter((rule) => rule.action !== 'ASSIGN' && scope.matches(rule, row));
    const pending =
      (calculated || !!field.rules?.sumFieldId || field.rules?.defaultSource === 'FIELD') &&
      scope.read(field.id, row) === undefined;
    return {
      ...base,
      hidden: base.hidden || active.some((rule) => rule.action === 'HIDE'),
      readOnly: base.readOnly || calculated || active.some((rule) => rule.action === 'LOCK'),
      calculated,
      pending,
      required:
        !pending &&
        !calculated &&
        (base.required ||
          active.some((rule) => rule.action === 'REQUIRED' && rule.stage === 'SAVE')),
    };
  };
}

function rowsOf(entity: BillEntity, store: Store) {
  return entity.key === 'head'
    ? [{ values: store.values } as Row]
    : (store.entries[entity.key] ?? []);
}

export function inspectRules(
  definition: BillDefinition,
  values: Record<string, unknown>,
  submit: boolean,
  mode: 'runtime' | 'preview' = 'runtime',
) {
  const store: Store = {
    values: (values.values ?? {}) as Values,
    entries: (values.entries ?? {}) as Store['entries'],
  };
  const trace: string[] = [];
  if (!definition.rules?.length) return { trace, incomplete: false };
  const { columns, steps, ordered, error } = businessPlan(definition);
  if (!columns || !steps) return { trace: [error], incomplete: true };
  const scope = ruleEvaluation(columns, steps, store);
  let incomplete = false;
  const preview = mode === 'preview';
  // 先展示按依赖完成的联动，再按配置次序校验。只记录预览中实际求值的条件，不采集原始字段值。
  const rules = preview
    ? [
        ...ordered.flatMap((id) => steps.get(id) ?? []),
        ...definition.rules.filter(
          (rule) => !rule.enabled || rule.action === 'CHECK' || rule.action === 'REQUIRED',
        ),
      ]
    : definition.rules;
  for (const rule of rules) {
    if (!rule.enabled || (!submit && rule.stage === 'SUBMIT')) {
      if (preview) trace.push(rule.name + (rule.enabled ? ' · 仅提交时校验' : ' · 已停用'));
      continue;
    }
    const target = columns.get(rule.targetId);
    if (!target) continue;
    const { entity, field } = target;
    // 受管字段由后端复核原值和默认值，客户端无法针对缺省字段给出可靠的错误提示。
    if (field.access) continue;
    const rows = rowsOf(entity, store);
    if (preview && !rows.length) trace.push(entity.name + ' / ' + rule.name + ' · 无分录，未执行');
    for (const [index, row] of rows.entries()) {
      const results: (boolean | undefined)[] | undefined = preview ? [] : undefined;
      const hit = scope.matches(rule, row.values, results);
      const value = scope.read(field.id, row.values);
      const location =
        entity.key === 'head'
          ? field.name
          : entity.name + '第' + (index + 1) + '行 / ' + field.name;
      const label = location + ' / ' + rule.name;
      const conditions =
        results && rule.conditions.length
          ? '（' +
            rule.conditions
              .map((test, position) => {
                const name = columns.get(test.fieldId)?.field.name ?? test.fieldId;
                const status =
                  position >= results.length
                    ? '跳过'
                    : results[position] === undefined
                      ? '待计算'
                      : results[position]
                        ? '成立'
                        : '不成立';
                return position + 1 + '. ' + name + ' ' + status;
              })
              .join('，') +
            '）'
          : '';
      if (
        hit === undefined ||
        ((rule.action === 'ASSIGN' || (hit && rule.action === 'REQUIRED')) && value === undefined)
      ) {
        incomplete = true;
        if (preview) trace.push(label + ' · 等待引用或服务端计算，未校验' + conditions);
        continue;
      }
      if (preview) trace.push(label + (hit ? ' · 成立' : ' · 不成立') + conditions);
      if (hit && (rule.action === 'CHECK' || (rule.action === 'REQUIRED' && isEmpty(value)))) {
        const path =
          entity.key === 'head'
            ? ['values', field.key]
            : ['entries', entity.key, index, 'values', field.key];
        return { trace, issue: { path, message: label + '：' + (rule.message?.trim() || '必填') } };
      }
    }
  }
  return { trace, incomplete };
}

/** 发布前就可检查组合循环，包含旧的默认值、显隐和汇总来源。运行时按同一顺序处理，避免递归触发值改变。 */
export function businessPlan(definition: BillDefinition) {
  const columns = columnIndex(definition);
  const ordered: string[] = [];
  const visited = new Set<string>();
  const visiting = new Set<string>();
  const steps = new Map<string, BillRule[]>();
  const edges = new Map<string, Set<string>>();
  for (const [id, { field }] of columns) {
    const settings = field.rules;
    const dependencies = new Set<string>();
    for (const dependency of [
      settings?.defaultFieldId,
      settings?.sumFieldId,
      settings?.visibleWhen?.fieldId,
      settings?.readOnlyWhen?.fieldId,
      settings?.filter?.fieldId,
      ...selectionIds(field),
    ]) {
      if (dependency) dependencies.add(dependency);
    }
    edges.set(id, dependencies);
  }
  for (const rule of definition.rules ?? []) {
    const target = columns.get(rule.targetId);
    if (!target || Array.from(ruleInputs(rule)).some((id) => !columns.has(id)))
      return { error: '业务规则“' + rule.name + '”引用的字段已失效' };
    if (!rule.enabled || rule.action === 'CHECK' || rule.action === 'REQUIRED') continue;
    const existing = steps.get(rule.targetId) ?? [];
    if (
      existing.length &&
      (rule.action === 'ASSIGN' || existing.some((item) => item.action === 'ASSIGN'))
    )
      return { error: '字段存在冲突的计算或锁定规则：' + rule.name };
    steps.set(rule.targetId, [...existing, rule]);
    for (const input of ruleInputs(rule)) edges.get(rule.targetId)?.add(input);
  }
  function visit(id: string): string | undefined {
    if (visited.has(id)) return;
    if (visiting.has(id))
      return (
        '业务规则存在循环依赖：' +
        Array.from([...visiting, id], (key) => columns.get(key)?.field.name ?? key).join(' → ')
      );
    visiting.add(id);
    for (const dependency of edges.get(id) ?? []) {
      const error = visit(dependency);
      if (error) return error;
    }
    visiting.delete(id);
    visited.add(id);
    const settings = columns.get(id)?.field.rules;
    if (
      steps.has(id) ||
      settings?.sumFieldId ||
      settings?.defaultFieldId ||
      settings?.visibleWhen ||
      settings?.readOnlyWhen ||
      settings?.hidden ||
      settings?.readOnly
    )
      ordered.push(id);
  }
  for (const id of columns.keys()) {
    const error = visit(id);
    if (error) return { error };
  }
  return { columns, ordered, steps };
}
export function compileBusinessRules(
  definition: BillDefinition,
  settle: (
    form: FormAccess,
    entity: BillEntity,
    field: BillField,
    index: number,
    locked: boolean,
  ) => void,
) {
  if (
    !definition.rules?.some((rule) => rule.enabled) &&
    !definition.entities.some((entity) =>
      entity.fields.some(
        (field) =>
          field.rules?.defaultSource === 'REFERENCE' &&
          !entity.fields.some((local) => local.id === field.rules?.defaultFieldId),
      ),
    )
  )
    return;
  const plan = businessPlan(definition);
  if (!plan.columns) return;
  const { columns, ordered, steps } = plan;
  return (form: FormAccess, changed?: Values) => {
    const store: Store = {
      values: form.getFieldValue('values') ?? {},
      entries: form.getFieldValue('entries') ?? {},
    };
    const scope = ruleEvaluation(columns, steps, store);
    const changedEntries = changed?.entries as Record<string, Row[]> | undefined;
    // 父字段与子行汇总可以双向依赖，修改任一行时按拓扑顺序重算相关表。
    let all =
      !changed ||
      !!changed.values ||
      Object.hasOwn(changed, 'bizDate') ||
      definition.entities.some((entry) => !!entry.parentEntryId);
    for (const id of ordered) {
      const { field, entity } = columns.get(id)!;
      const isHead = entity.key === 'head';
      const rules = steps.get(id) ?? [];
      const calculated =
        !!field.rules?.sumFieldId || rules.some((rule) => rule.action === 'ASSIGN');
      rowsOf(entity, store).forEach((row, index) => {
        if (!isHead && !all && !changedEntries?.[entity.key]?.[index]) return;
        const settings = field.rules;
        if (!calculated) {
          const dependencies = [
            settings?.defaultFieldId,
            settings?.visibleWhen?.fieldId,
            settings?.readOnlyWhen?.fieldId,
          ];
          if (dependencies.some((source) => source && scope.read(source, row.values) === undefined))
            return;
          // 新规则与字段属性共用原值恢复，避免引用已还原、关联属性仍保留临时值。
          settle(
            form,
            entity,
            field,
            index,
            rules.some((rule) => scope.matches(rule, row.values)),
          );
          if (isHead) {
            const current = form.getFieldValue('values');
            if (current !== store.values) all = true;
            store.values = current;
          } else {
            store.entries = form.getFieldValue('entries');
          }
          return;
        }
        const next = scope.read(id, row.values);
        if (next === undefined || equalFieldValues(field, next, row.values[field.key])) return;
        const path = isHead ? ['values'] : ['entries', entity.key, index, 'values'];
        form.setFieldValue([...path, field.key], next);
        // AntD 更新后返回新的表单快照，后继步骤只读新快照。
        if (isHead) {
          store.values = form.getFieldValue('values');
          all = true;
        } else store.entries = form.getFieldValue('entries');
      });
    }
  };
}
