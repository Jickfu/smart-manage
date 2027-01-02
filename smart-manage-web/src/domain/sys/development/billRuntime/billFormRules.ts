import { compileBusinessRules } from './businessRules';
import type { FormInstance } from 'antd';
import {
  formValuesFor,
  initialFieldValue,
  carriedValue,
  isCalculatedField,
  isEmpty,
} from './billValues';
import { equalFieldValues, fieldState, sumValues } from './fieldRules';
import type { BillDefinition, BillEntity, BillField, BillRecord } from './types';

export type FormAccess = Pick<FormInstance, 'getFieldValue' | 'setFieldValue'>;
type Values = Record<string, unknown>;
type Row = { id?: string; values: Values; cleared?: Record<string, boolean> };

/** 程序恢复只回退仍跟随引用的快照。显式清空即使与原引用的空属性相同也必须保留。 */
function followsReference(target: BillField, source: unknown, row: Row) {
  return (
    !target.access &&
    !row.cleared?.[target.id] &&
    equalFieldValues(target, row.values[target.key], carriedValue(target, source))
  );
}

function rowRules(
  definition: BillDefinition,
  entity: BillEntity,
  restoreEntries?: (
    form: FormAccess,
    field: BillField,
    current: unknown,
    restored: unknown,
  ) => void,
) {
  const fields = new Map(entity.fields.map((field) => [field.id, field]));
  const receivers = new Map<string, BillField[]>();
  for (const field of entity.fields) {
    const rules = field.rules;
    if (rules?.defaultSource === 'REFERENCE' && rules.defaultFieldId)
      receivers.set(rules.defaultFieldId, [...(receivers.get(rules.defaultFieldId) ?? []), field]);
  }
  const triggers = new Map<string, BillField[]>();
  for (const plugin of definition.plugins) {
    if (!plugin.enabled || plugin.event !== 'form.change' || plugin.key !== 'clearValue') continue;
    const trigger = fields.get(plugin.triggerId ?? '');
    const target = plugin.bindings.target;
    if (trigger && target) triggers.set(target, [...(triggers.get(target) ?? []), trigger]);
  }

  // 显隐、只读和默认值可能引用后面的字段。按依赖先后还原，避免结果受控件顺序影响。
  const ordered: BillField[] = [];
  const seen = new Set<string>();
  const deferredDefaults = new Set<string>();
  function visit(fieldId?: string | null) {
    if (!fieldId || seen.has(fieldId)) return;
    const field = fields.get(fieldId);
    const rules = field?.rules;
    if (
      !field ||
      !rules ||
      rules.sumFieldId ||
      !(
        rules.visibleWhen ||
        rules.hidden ||
        rules.readOnly ||
        rules.readOnlyWhen ||
        rules.defaultSource === 'REFERENCE' ||
        rules.defaultSource === 'FIELD'
      )
    )
      return;
    seen.add(fieldId);
    visit(rules.visibleWhen?.fieldId);
    visit(rules.readOnlyWhen?.fieldId);
    visit(rules.defaultFieldId);
    for (const trigger of triggers.get(fieldId) ?? []) visit(trigger.id);
    if (
      rules.defaultSource === 'REFERENCE' ||
      (rules.defaultSource === 'FIELD' &&
        rules.defaultFieldId &&
        (deferredDefaults.has(rules.defaultFieldId) ||
          isCalculatedField(definition, rules.defaultFieldId)))
    )
      deferredDefaults.add(fieldId);
    ordered.push(field);
  }
  entity.fields.forEach((field) => visit(field.id));

  // 更新同一份表单，字段联动、预览与提交都读到可保存的值。不可写字段不能保留临时输入。
  return (
    form: FormAccess,
    path: (string | number)[],
    previous?: Values,
    selected?: BillField,
    locked = false,
  ) => {
    if (!ordered.length && !locked) return;
    const values: Values = { ...form.getFieldValue(path) };
    const initial = (field: BillField) =>
      initialFieldValue(field, form.getFieldValue('bizDate'), (id) => {
        const local = fields.get(id);
        if (local) return values[local.key];
        const head = definition.entities[0]?.fields.find((item) => item.id === id);
        return head ? form.getFieldValue(['values', head.key]) : undefined;
      });
    const original = (field: BillField) => (previous ? previous[field.key] : initial(field));
    function setValue(field: BillField, value: unknown) {
      values[field.key] = value;
      form.setFieldValue([...path, field.key], value);
    }
    function changedTrigger(trigger: BillField) {
      const state = fieldState(trigger, entity, values);
      return (
        !state.hidden &&
        !state.readOnly &&
        !equalFieldValues(trigger, values[trigger.key], original(trigger))
      );
    }
    for (const field of selected ? [selected] : ordered) {
      // 作为显隐依据的引用属性还未解析，不能把暂时不可见误作最终隐藏，提前清空取值。
      const condition = field.rules?.visibleWhen?.fieldId;
      if (
        condition &&
        deferredDefaults.has(condition) &&
        values[fields.get(condition)!.key] === undefined
      )
        continue;
      const { hidden, readOnly } = fieldState(field, entity, values);
      const current = values[field.key];
      // 只初始化尚未赋值的属性及其同行默认值。手填、主动清空和已保存的值都不会再次被覆盖。
      const pending = current === undefined && deferredDefaults.has(field.id);
      if (!locked && !hidden && !readOnly) {
        if (pending) {
          const value = initial(field);
          if (value !== undefined) setValue(field, value);
        }
        continue;
      }
      // 与服务端一致，只有明确的同一行清空动作才允许写空，触发项改回原值后恢复原值。
      if (
        !locked &&
        hidden &&
        !readOnly &&
        isEmpty(current) &&
        triggers.get(field.id)?.some(changedTrigger)
      )
        continue;
      // 隐藏的属性接收字段在新行中留空，已有行保留原快照，与服务端还原规则一致。
      const restored =
        !previous && field.rules?.defaultSource === 'REFERENCE' ? null : original(field);
      if (equalFieldValues(field, current, restored) && !(pending && restored === null)) continue;
      setValue(field, restored);
      // 程序还原引用不会再次触发 onValuesChange，只有仍跟随该引用的属性才一同恢复。
      for (const target of receivers.get(field.id) ?? []) {
        const cleared = target.rules?.onlyEmpty
          ? form.getFieldValue([...path.slice(0, -1), 'cleared'])
          : undefined;
        if (!followsReference(target, current, { values, cleared })) continue;
        setValue(target, original(target));
      }
      restoreEntries?.(form, field, current, restored);
    }
  };
}

/** 以单据打开时的快照为基准。只按持久化 ID 找原行，复制、排序、删行不沿用位置。 */
export function createBillFormRules(definition: BillDefinition, previous?: BillRecord) {
  const [head, ...tables] = definition.entities;
  const originalHead = previous && formValuesFor(head!, previous);
  const entries = tables.map((entity) => {
    const originals = new Map(
      (previous?.entries[entity.key] ?? []).map((row) => [row.id, formValuesFor(entity, row)]),
    );
    const totals = head!.fields.flatMap((total) => {
      if (!total.rules?.sumFieldId) return [];
      const source = entity.fields.find((field) => field.id === total.rules?.sumFieldId);
      return source ? [{ total, source }] : [];
    });
    const fromHead = entity.fields.filter(
      (target) =>
        target.rules?.defaultSource === 'REFERENCE' &&
        head!.fields.some((source) => source.id === target.rules?.defaultFieldId) &&
        !previous?.lockedFields?.includes(target.id),
    );
    return { entity, originals, totals, fromHead, settle: rowRules(definition, entity) };
  });
  const settleHead = rowRules(definition, head!, (form, source, current, restored) => {
    // 单头显隐或只读恢复时按持久化行标识寻找旧值。新增行跟随还原后的单头。
    for (const { entity, originals, fromHead } of entries) {
      const targets = fromHead.filter((target) => target.rules?.defaultFieldId === source.id);
      if (!targets.length) continue;
      const rows: Row[] = form.getFieldValue(['entries', entity.key]) ?? [];
      rows.forEach((row, index) => {
        const prior = row.id ? originals.get(row.id) : undefined;
        for (const target of targets) {
          if (!followsReference(target, current, row)) continue;
          const value = prior ? prior[target.key] : carriedValue(target, restored);
          form.setFieldValue(['entries', entity.key, index, 'values', target.key], value);
        }
      });
    }
  });

  // 规则计划统筹原有显隐、只读、默认值和明细合计，不能在上游计算前按旧值执行一次。
  const applyBusiness = compileBusinessRules(definition, (form, entity, field, index, locked) => {
    if (entity.key === 'head') {
      settleHead(form, ['values'], originalHead, field, locked);
      return;
    }
    const detail = entries.find((item) => item.entity.id === entity.id);
    if (!detail) return;
    const path = ['entries', entity.key, index];
    const id = form.getFieldValue([...path, 'id']);
    detail.settle(
      form,
      [...path, 'values'],
      id ? detail.originals.get(id) : undefined,
      field,
      locked,
    );
  });
  if (applyBusiness) return applyBusiness;
  return (form: FormAccess, changed?: Values) => {
    const changedEntries = changed?.entries as Record<string, Row[]> | undefined;
    const allRows = !changed || Object.hasOwn(changed, 'bizDate');
    for (const { entity, originals, totals, settle } of entries) {
      const changes = changedEntries?.[entity.key];
      if (!allRows && !changes) continue;
      const path = ['entries', entity.key];
      const rows: Row[] = form.getFieldValue(path) ?? [];
      rows.forEach((row, index) => {
        if (!allRows && !changes?.[index]) return;
        settle(form, [...path, index, 'values'], row.id ? originals.get(row.id) : undefined);
      });
      // 服务端同样先处理分录，再计算单头合计，最后校验单头字段。
      const settled: Row[] = form.getFieldValue(path) ?? [];
      for (const { total, source } of totals) {
        const amount = sumValues(
          settled.map((row) => row.values[source.key]),
          source.type === 'INTEGER' ? 0 : (source.scale ?? 2),
          total.type === 'INTEGER' ? 0 : (total.scale ?? 2),
        );
        form.setFieldValue(['values', total.key], amount);
      }
    }
    settleHead(form, ['values'], originalHead);
  };
}
