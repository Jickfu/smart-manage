import { useCallback, useMemo, useState } from 'react';
import type { FormInstance } from 'antd';
import type { PageNoticeConfig } from '@/domain/common/component/PageNotice';
import {
  getBillFormHandler,
  type BillFormValue,
  type BillFormHandler,
} from '@/domain/common/registry/domainExtensions';
import { sumValues } from './fieldRules';
import { isReference, isMultiple, isEmpty } from './billValues';
import type { BillDefinition, BillField } from './types';

type FormAccess = Pick<FormInstance, 'getFieldValue' | 'setFieldValue'>;
type Path = (string | number)[];
type Step = (
  changes: object,
  form: FormAccess,
  updates: Map<string, BillFormValue>,
  path: Path,
) => void;

// 引用选择器可能保存整条候选记录，插件只能获得只读副本，回填也不能带入多余属性。
function fieldValue(field: BillField, value: unknown): BillFormValue {
  if (value == null) return null;
  if (isMultiple(field)) {
    if (!Array.isArray(value)) throw new Error('多选值须为数组');
    const scalar = {
      ...field,
      type: field.type === 'MULTI_ENUM' ? 'ENUM' : 'REFERENCE',
    } as BillField;
    return Object.freeze(
      value.map((item) => {
        const converted = fieldValue(scalar, item);
        if (
          typeof converted === 'string' ||
          (converted && typeof converted === 'object' && 'id' in converted)
        )
          return converted;
        throw new Error('多选成员无效');
      }),
    );
  }
  if (isReference(field)) {
    const reference = value as { id?: unknown; name?: unknown };
    if (typeof reference.id === 'string' && typeof reference.name === 'string')
      return Object.freeze({ id: reference.id, name: reference.name });
  } else if (field.type === 'BOOLEAN') {
    if (typeof value === 'boolean') return value;
  } else if (typeof value === 'string') return value;
  throw new Error('参数类型不匹配');
}

function createStep(
  handler: BillFormHandler,
  params: Map<string, BillField>,
  event: string,
  trigger?: string,
): Step {
  const invoke = handler.create();
  return (changes, form, updates, path) => {
    const changed: string[] = [];
    for (const [name, field] of params) if (Object.hasOwn(changes, field.key)) changed.push(name);
    if (event === 'form.change' && (trigger ? !Object.hasOwn(changes, trigger) : !changed.length))
      return;
    const values: Record<string, BillFormValue> = {};
    for (const [name, field] of params) {
      values[name] = updates.has(field.key)
        ? updates.get(field.key)!
        : fieldValue(field, form.getFieldValue([...path, field.key]));
    }
    const result = invoke(
      Object.freeze({ event, values: Object.freeze(values), changed: Object.freeze(changed) }),
    );
    if (!result || Object.getPrototypeOf(result) !== Object.prototype)
      throw new Error('插件必须同步返回参数值');
    for (const [name, value] of Object.entries(result)) {
      const field = params.get(name);
      if (!field || !handler.writable.includes(name) || value === undefined)
        throw new Error('插件返回了无效参数');
      if (event === 'form.unload') throw new Error('卸载时不可回写表单');
      if (event === 'form.init' && !isEmpty(values[name])) continue;
      if (field.rules?.readOnly || field.rules?.sumFieldId || field.rules?.hidden)
        throw new Error('不可写入只读字段');
      updates.set(field.key, fieldValue(field, value));
    }
  };
}

/** 每个页面、每次打开预览都独立装配。后端操作插件和禁用项不进入表单分派。 */
export function createBillFormHandlers(definition: BillDefinition) {
  const steps: { key: string; event: string; entity: string; run: Step }[] = [];
  const totals = definition.entities[0]!.fields.flatMap((total) => {
    if (!total.rules?.sumFieldId) return [];
    for (const section of definition.entities.slice(1)) {
      const source = section.fields.find((item) => item.id === total.rules?.sumFieldId);
      if (source) return [{ total, section, source }];
    }
    return [];
  });
  for (const entry of definition.plugins) {
    if (!entry.enabled || !entry.event.startsWith('form.')) continue;
    const entity = entry.triggerId
      ? definition.entities.find((item) =>
          item.fields.some((field) => field.id === entry.triggerId),
        )
      : definition.entities[0];
    if (!entity) return { error: '触发字段无效，请检查编辑界面插件' };
    const fields = new Map(entity.fields.map((field) => [field.id, field]));
    const handler = getBillFormHandler(entry.key);
    if (!handler) return { error: '编辑界面插件“' + entry.key + '”未部署，请检查前端扩展。' };
    const params = new Map<string, BillField>();
    for (const [name, id] of Object.entries(entry.bindings)) {
      const field = fields.get(id);
      if (!field || Object.hasOwn(Object.prototype, name) || name === 'prototype')
        return { error: '编辑界面插件“' + entry.key + '”的字段绑定无效。' };
      params.set(name, field);
    }
    if (handler.writable.some((name) => !params.has(name)))
      return { error: '编辑界面插件“' + entry.key + '”缺少可写参数绑定。' };
    try {
      steps.push({
        key: entry.key,
        entity: entity.key,
        event: entry.event,
        run: createStep(
          handler,
          params,
          entry.event,
          fields.get(
            entry.triggerId ??
              (entry.key === 'copyEmpty' || entry.key === 'copyValue'
                ? entry.bindings.source
                : undefined) ??
              '',
          )?.key,
        ),
      });
    } catch {
      return { error: '编辑界面插件“' + entry.key + '”初始化失败，请检查前端扩展。' };
    }
  }
  function dispatch(event: string, changed: Record<string, unknown>, form: FormAccess) {
    const pending: { path: Path; values: Map<string, BillFormValue> }[] = [];
    function visit(entity: string, path: Path, changes: object) {
      const updates = new Map<string, BillFormValue>();
      for (const step of steps) {
        if (step.event !== event || step.entity !== entity) continue;
        try {
          step.run(changes, form, updates, path);
        } catch {
          return '编辑界面插件“' + step.key + '”运行失败，请检查配置并重新打开页面。';
        }
      }
      if (updates.size) pending.push({ path, values: updates });
    }
    if (event !== 'form.change' || (changed.values && typeof changed.values === 'object')) {
      const error = visit('head', ['values'], changed.values ?? {});
      if (error) return error;
    }
    const entries = changed.entries as
      | Record<string, ({ values?: object } | undefined)[]>
      | undefined;
    if (entries) {
      for (const [entity, rows] of Object.entries(entries)) {
        if (!Array.isArray(rows)) continue;
        for (const [index, row] of rows.entries()) {
          // Form.List 增删、复制和排序返回完整行（含 id 键），只重算合计。
          // 单元格编辑只携带变动字段，包括用户主动清空的字段。
          if (!row?.values || Object.hasOwn(row, 'id')) continue;
          const error = visit(entity, ['entries', entity, index, 'values'], row.values);
          if (error) return error;
        }
      }
    }
    // 整次事件成功后再写入，程序赋值不递归触发 onValuesChange。
    for (const { path, values } of pending)
      for (const [name, value] of values) form.setFieldValue([...path, name], value);
    if (entries || event === 'form.init')
      for (const { total, section, source } of totals) {
        const rows = form.getFieldValue(['entries', section.key]) ?? [];
        const amount = sumValues(
          rows.map((row: { values?: Record<string, unknown> }) => row?.values?.[source.key]),
          source.type === 'INTEGER' ? 0 : (source.scale ?? 2),
        );
        form.setFieldValue(['values', total.key], amount);
      }
  }
  return {
    change: (changed: Record<string, unknown>, form: FormAccess) =>
      dispatch('form.change', changed, form),
    init: (form: FormAccess) => dispatch('form.init', {}, form),
    unload: (form: FormAccess) => dispatch('form.unload', {}, form),
  };
}

export function useBillFormHandlers(definition: BillDefinition, enabled: boolean, isNew = true) {
  const handlers = useMemo(
    () => (enabled ? createBillFormHandlers(definition) : undefined),
    [definition, enabled],
  );
  const [failed, setFailed] = useState<{ handlers: typeof handlers; message: string }>();
  const message =
    handlers?.error ?? (failed && failed.handlers === handlers ? failed.message : undefined);
  const notice: PageNoticeConfig | undefined = message
    ? { key: 'bill-plugin', type: 'error', title: message }
    : undefined;
  const init = useCallback(
    (form: FormAccess) => {
      if (!handlers) return;
      const error = isNew ? handlers.init?.(form) : undefined;
      if (error) setFailed({ handlers, message: error });
      return () => {
        handlers.unload?.(form);
      };
    },
    [handlers, isNew],
  );
  return {
    notice,
    init,
    change(changed: Record<string, unknown>, form: FormAccess) {
      if (!handlers || message) return;
      const error = handlers.change?.(changed, form);
      if (error) setFailed({ handlers, message: error });
    },
  };
}
