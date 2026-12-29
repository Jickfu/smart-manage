import type { FormInstance } from 'antd';
import { formValuesFor, initialFieldValue, isEmpty } from './billValues';
import { equalFieldValues, fieldState, sumValues } from './fieldRules';
import type { BillDefinition, BillEntity, BillField, BillRecord } from './types';

export type FormAccess = Pick<FormInstance, 'getFieldValue' | 'setFieldValue'>;
type Values = Record<string, unknown>;
type Row = { id?: string; values: Values };

function rowRules(definition: BillDefinition, entity: BillEntity) {
  const fields = new Map(entity.fields.map((field) => [field.id, field]));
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
  function visit(fieldId?: string | null) {
    if (!fieldId || seen.has(fieldId)) return;
    const field = fields.get(fieldId);
    const rules = field?.rules;
    if (
      !field ||
      !rules ||
      rules.sumFieldId ||
      !(rules.visibleWhen || rules.hidden || rules.readOnly || rules.readOnlyWhen)
    )
      return;
    seen.add(fieldId);
    visit(rules.visibleWhen?.fieldId);
    visit(rules.readOnlyWhen?.fieldId);
    visit(rules.defaultFieldId);
    for (const trigger of triggers.get(fieldId) ?? []) visit(trigger.id);
    ordered.push(field);
  }
  entity.fields.forEach((field) => visit(field.id));

  // 更新同一份表单，字段联动、预览与提交都读到可保存的值。不可写字段不能保留临时输入。
  return (form: FormAccess, path: (string | number)[], previous?: Values) => {
    if (!ordered.length) return;
    const values: Values = { ...form.getFieldValue(path) };
    const original = (field: BillField) =>
      previous
        ? previous[field.key]
        : initialFieldValue(
            field,
            form.getFieldValue('bizDate'),
            (id) => values[fields.get(id)?.key ?? ''],
          );
    function changedTrigger(trigger: BillField) {
      const state = fieldState(trigger, entity, values);
      return (
        !state.hidden &&
        !state.readOnly &&
        !equalFieldValues(trigger, values[trigger.key], original(trigger))
      );
    }
    for (const field of ordered) {
      const { hidden, readOnly } = fieldState(field, entity, values);
      if (!hidden && !readOnly) continue;
      const current = values[field.key];
      // 与服务端一致，只有明确的同一行清空动作才允许写空，触发项改回原值后恢复原值。
      if (hidden && !readOnly && isEmpty(current) && triggers.get(field.id)?.some(changedTrigger))
        continue;
      const restored = original(field);
      if (equalFieldValues(field, current, restored)) continue;
      values[field.key] = restored;
      form.setFieldValue([...path, field.key], restored);
    }
  };
}

/** 以单据打开时的快照为基准。只按持久化 ID 找原行，复制、排序、删行不沿用位置。 */
export function createBillFormRules(definition: BillDefinition, previous?: BillRecord) {
  const [head, ...tables] = definition.entities;
  const originalHead = previous && formValuesFor(head!, previous);
  const settleHead = rowRules(definition, head!);
  const entries = tables.map((entity) => {
    const originals = new Map(
      (previous?.entries[entity.key] ?? []).map((row) => [row.id, formValuesFor(entity, row)]),
    );
    const totals = head!.fields.flatMap((total) => {
      if (!total.rules?.sumFieldId) return [];
      const source = entity.fields.find((field) => field.id === total.rules?.sumFieldId);
      return source ? [{ total, source }] : [];
    });
    return { entity, originals, totals, settle: rowRules(definition, entity) };
  });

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
