import { useCallback, useMemo, useState, useRef } from 'react';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import type { BillControlEvent, BillEventDispatch } from './billEventContext';
import type { PageNoticeConfig } from '@/domain/common/component/PageNotice';
import {
  getBillFormHandler,
  type BillFormValue,
  type BillFormHandler,
} from '@/domain/common/registry/domainExtensions';
import { createBillFormRules, type FormAccess } from './billFormRules';
import {
  isCalculatedField,
  isReference,
  isMultiple,
  isEmpty,
  referenceValue,
  initialReferenceValue,
  unresolvedReference,
} from './billValues';
import type { ApplyReferenceDefaults } from './referenceResolution';
import type { BillDefinition, BillField, BillRecord } from './types';

type Path = (string | number)[];
type Step = (
  changes: object,
  form: FormAccess,
  updates: Map<string, BillFormValue>,
  path: Path,
  action?: BillControlEvent,
) => false | void;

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
  protectedFields: ReadonlySet<string>,
  trigger?: string,
): Step {
  const invoke = handler.create();
  return (changes, form, updates, path, action) => {
    const changed: string[] = [];
    for (const [name, field] of params) if (Object.hasOwn(changes, field.key)) changed.push(name);
    if (event === 'form.change' && (trigger ? !Object.hasOwn(changes, trigger) : !changed.length))
      return;
    const values: Record<string, BillFormValue> = {};
    for (const [name, field] of params) {
      values[name] = updates.has(field.key)
        ? updates.get(field.key)!
        : fieldValue(
            field,
            action?.snapshot
              ? action.snapshot[field.key]
              : form.getFieldValue([...path, field.key]),
          );
    }
    const result = invoke(
      Object.freeze({
        event,
        values: Object.freeze(values),
        changed: Object.freeze(changed),
        ...(action
          ? {
              operation: action.operation,
              triggerId: action.triggerId,
              rowIndex: action.rowIndex,
              targetIndex: action.targetIndex,
              fileName: action.fileName,
              fileSize: action.fileSize,
            }
          : {}),
      }),
    );
    if (action && result === false) return false;
    if (!result || Object.getPrototypeOf(result) !== Object.prototype)
      throw new Error('插件必须同步返回参数值');
    for (const [name, value] of Object.entries(result)) {
      const field = params.get(name);
      if (!field || !handler.writable.includes(name) || value === undefined)
        throw new Error('插件返回了无效参数');
      if (event === 'form.unload' || action) throw new Error('仅初始化和值改变时可回写表单');
      if (event === 'form.init' && !isEmpty(values[name])) continue;
      // 同一插件可用于手建单和下推单。仅跳过本单受保护的输出，后续插件仍读取原值。
      if (protectedFields.has(field.id)) continue;
      if (field.rules?.readOnly || field.rules?.sumFieldId || field.rules?.hidden)
        throw new Error('不可写入只读字段');
      updates.set(field.key, fieldValue(field, value));
    }
  };
}

/** 每个页面、每次打开预览都独立装配。后端操作插件和禁用项不进入表单分派。 */
export function createBillFormHandlers(definition: BillDefinition, previous?: BillRecord) {
  const steps: {
    key: string;
    event: string;
    entity: string;
    triggerId?: string | null;
    run: Step;
  }[] = [];
  const applyRules = createBillFormRules(definition, previous);
  const protectedFields = new Set(previous?.lockedFields);
  for (const entity of definition.entities)
    for (const field of entity.fields) if (field.access) protectedFields.add(field.id);
  if (definition.dataPolicy?.selfField) protectedFields.add(definition.dataPolicy.selfField);
  const objectKeys = new Map(
    definition.entities.map((entity) => [
      entity.key,
      entity.fields.filter((field) => field.target === 'BILL').map((field) => field.key),
    ]),
  );
  const bindings = new Map(
    definition.entities.map((entity) => {
      const sources = new Map(entity.fields.map((field) => [field.id, field.key]));
      return [
        entity.key,
        entity.fields.flatMap((target) => {
          const rules = target.rules;
          if (rules?.defaultSource !== 'REFERENCE' || protectedFields.has(target.id)) return [];
          const source = sources.get(rules.defaultFieldId ?? '');
          return source ? [{ source, target: target.key, property: rules.referenceProperty }] : [];
        }),
      ];
    }),
  );
  const applyReferenceDefaults: ApplyReferenceDefaults = (
    form,
    entity,
    source,
    option,
    rowIndex,
  ) => {
    const row = rowIndex === undefined ? [] : ['entries', entity, rowIndex];
    // 历史值、复制后手改的值均保留。响应只能补全当前行同一引用仍待解析的属性。
    const path = [...row, 'values'];
    const current = form.getFieldValue([...path, source.key]);
    if (current?.id !== option.id || (current.name && (current.number || !option.number))) return;
    form.setFieldValue([...path, source.key], option);
    // 引用与控制显隐的字段可能分别异步返回，按行规则的依赖顺序统一带出。
    if (
      definition.rules?.length ||
      bindings.get(entity)?.some((binding) => binding.source === source.key)
    )
      applyRules(form);
  };
  for (const entry of definition.plugins) {
    if (!entry.enabled || !entry.event.startsWith('form.')) continue;
    const entity = entry.triggerId
      ? definition.entities.find(
          (item) =>
            item.id === entry.triggerId ||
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
    // 自定义界面处理器的可写参数由前端声明，装配时也要核对，避免先写入再被重算覆盖。
    for (const name of handler.writable) {
      const target = params.get(name);
      if (!target) return { error: '编辑界面插件“' + entry.key + '”缺少可写参数绑定。' };
      if (isCalculatedField(definition, target.id))
        return { error: '编辑界面插件“' + entry.key + '”不能回填计算字段“' + target.name + '”。' };
    }
    try {
      steps.push({
        key: entry.key,
        entity: entity.key,
        event: entry.event,
        triggerId: entry.triggerId,
        run: createStep(
          handler,
          params,
          entry.event,
          protectedFields,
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
    const pending: { path: Path; values: Map<string, unknown> }[] = [];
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
      // 同一对象在两个引用字段中可以有不同的名称、过滤或属性。复制插件只传递标识。
      const writes = new Map<string, unknown>(updates);
      for (const key of objectKeys.get(entity) ?? []) {
        if (updates.has(key)) writes.set(key, unresolvedReference(updates.get(key)));
      }
      // 更换或清空引用时重新带出，显式填写和插件指定的值优先。合计在批量写回后计算。
      for (const { source, target, property } of bindings.get(entity) ?? []) {
        if (updates.has(target) || Object.hasOwn(changes, target)) continue;
        if (writes.has(source))
          writes.set(target, initialReferenceValue(writes.get(source), property));
        else if (event === 'form.change' && Object.hasOwn(changes, source))
          writes.set(target, referenceValue(form.getFieldValue([...path, source]), property));
      }
      if (writes.size) pending.push({ path, values: writes });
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
          // Form.List 增删、复制和排序返回完整行（含 id 键），只更新字段规则和合计。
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
    if (event !== 'form.unload') applyRules(form, event === 'form.init' ? undefined : changed);
  }
  function notify(action: BillControlEvent, form: FormAccess) {
    const cancellable =
      action.event.startsWith('form.before') || action.event === 'form.buttonClick';
    for (const step of steps) {
      if (step.event !== action.event || (step.triggerId ?? undefined) !== action.triggerId)
        continue;
      const path =
        action.rowIndex === undefined
          ? ['values']
          : ['entries', step.entity, action.rowIndex, 'values'];
      try {
        if (step.run({}, form, new Map(), path, action) === false && cancellable) return false;
      } catch {
        return (
          '编辑界面插件“' + step.key + '”运行失败（' + step.event + '），请检查配置并重新打开页面。'
        );
      }
    }
    return true;
  }
  return {
    notify,
    applyReferenceDefaults,
    change: (changed: Record<string, unknown>, form: FormAccess) =>
      dispatch('form.change', changed, form),
    init(form: FormAccess) {
      // 暂存单升级后合计来源可能变化。编辑时先按新定义重算，保留原字段且不执行新增插件。
      if (previous) return applyRules(form);
      return dispatch('form.init', {}, form);
    },
    unload: (form: FormAccess) => dispatch('form.unload', {}, form),
  };
}

export function useBillFormHandlers(
  definition: BillDefinition,
  enabled: boolean,
  previous?: BillRecord,
) {
  const handlers = useMemo(
    () => (enabled ? createBillFormHandlers(definition, previous) : undefined),
    [definition, enabled, previous],
  );
  const active = useRef<FormAccess | null>(null);
  const feedback = useOperationFeedback();
  const [failed, setFailed] = useState<{ handlers: typeof handlers; message: string }>();
  const message =
    handlers?.error ?? (failed && failed.handlers === handlers ? failed.message : undefined);
  const notice: PageNoticeConfig | undefined = message
    ? { key: 'bill-plugin', type: 'error', title: message }
    : undefined;
  const init = useCallback(
    (form: FormAccess) => {
      if (!handlers) return;
      active.current = form;
      const error = handlers.init?.(form);
      if (error) setFailed({ handlers, message: error });
      return () => {
        active.current = null;
        handlers.unload?.(form);
      };
    },
    [handlers],
  );
  const notify: BillEventDispatch = useCallback(
    (action) => {
      if (!handlers) return true;
      if (message || !active.current) return false;
      const result = handlers.notify?.(action, active.current);
      if (typeof result === 'string') setFailed({ handlers, message: result });
      if (result === false) feedback.warning('编辑界面插件已阻止本次操作，请检查所需字段');
      return result === true;
    },
    [handlers, message, feedback],
  );
  return {
    notify,
    applyReferenceDefaults: !message ? handlers?.applyReferenceDefaults : undefined,
    notice,
    init,
    change(changed: Record<string, unknown>, form: FormAccess) {
      if (!handlers || message) return;
      const error = handlers.change?.(changed, form);
      if (error) setFailed({ handlers, message: error });
    },
  };
}
