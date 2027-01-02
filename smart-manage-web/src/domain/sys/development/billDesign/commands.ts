import { isCalculatedField, isMultiple, referenceProperties } from '../billRuntime/billValues';
import { commandNames } from '../billRuntime/commandModel';
import type {
  BillActionInput,
  BillActionStep,
  BillButtonCommand,
  BillDefinition,
  BillField,
} from '../billRuntime/types';
import { acceptsDraftValue } from './designOptions';
import type { DesignCatalog } from './types';

export const remainingPlanKey = 'fillRemaining.v1';

export function commandFields(
  definition: BillDefinition,
  command: BillButtonCommand,
  parameter: string,
) {
  if (command.handler !== remainingPlanKey) return definition.entities[0]?.fields ?? [];
  const children = definition.entities.filter(
    (item) =>
      item.parentEntryId &&
      item.quantityFieldId &&
      (parameter === 'quantity' || item.parentQuantityFieldId === command.bindings?.quantity) &&
      (parameter === 'quantity' ||
        parameter === 'allocated' ||
        item.quantityFieldId === command.bindings?.allocated),
  );
  return definition.entities.flatMap((entity) => {
    if (parameter === 'quantity')
      return entity.fields.filter((field) =>
        children.some((child) => child.parentQuantityFieldId === field.id),
      );
    if (parameter === 'allocated')
      return entity.fields.filter((field) =>
        children.some((child) => child.quantityFieldId === field.id),
      );
    return children.some(
      (child) => (parameter === 'date' ? child.parentEntryId : child.id) === entity.id,
    )
      ? entity.fields
      : [];
  });
}

/** 和服务参数校验共用输入来源，引用基础属性与业务规则保持一致。 */
export function serviceInputs(
  definition: BillDefinition,
  command: BillButtonCommand,
  catalog: DesignCatalog,
  step: BillActionStep,
  index: number,
  type: BillField['type'],
) {
  const options: { label: string; input: BillActionInput }[] = [
    { label: '固定值', input: { kind: 'LITERAL', literal: type === 'BOOLEAN' ? false : '' } },
  ];
  const scope = definition.entities.find((entity) => entity.id === step.entityId);
  for (const entity of definition.entities) {
    const readable =
      entity.key === 'head' || entity.id === step.entityId || entity.id === scope?.parentEntryId;
    for (const field of entity.fields) {
      const label = entity.name + ' / ' + field.name;
      if (readable && field.type === type)
        options.push({ label, input: { kind: 'FIELD', source: field.id } });
      if (readable && !isMultiple(field))
        for (const property of referenceProperties(field)) {
          if ((property.type === 'ENUM' ? 'TEXT' : property.type) === type)
            options.push({
              label: label + ' / ' + property.name,
              input: { kind: 'FIELD', source: field.id, property: property.id },
            });
        }
      if (
        (type === 'INTEGER' || type === 'DECIMAL') &&
        field.type === type &&
        entity.key !== 'head' &&
        (scope?.key === 'head' || entity.parentEntryId === scope?.id)
      ) {
        options.push({ label: '合计 / ' + label, input: { kind: 'SUM', source: field.id } });
      }
    }
  }
  if (type === 'DATE')
    options.push({ label: '运行参数 / 业务日期', input: { kind: 'CONTEXT', source: 'bizDate' } });
  if (type === 'TEXT')
    for (const [source, label] of Object.entries({
      userId: '操作人 ID',
      orgId: '当前组织 ID',
      billId: '当前单据 ID',
    })) {
      options.push({ label: '运行参数 / ' + label, input: { kind: 'CONTEXT', source } });
    }
  command.steps?.slice(0, index).forEach((previous, position) => {
    if (previous.when || previous.entityId !== step.entityId) return;
    const handler = catalog.commands?.find((item) => item.key === previous.handler);
    for (const parameter of handler?.parameters ?? []) {
      if (handler?.writable.includes(parameter.key) && parameter.types.includes(type)) {
        options.push({
          label: '步骤 ' + (position + 1) + ' / ' + handler.name + ' / ' + parameter.name,
          input: { kind: 'OUTPUT', source: previous.id + '.' + parameter.key },
        });
      }
    }
  });
  return options;
}

// 配置文件省略空属性，服务端草稿可能显式返回 null。固定值内容由独立输入控件维护。
export function matchesInput(option: BillActionInput, input: BillActionInput | undefined) {
  return (
    option.kind === input?.kind &&
    (option.source ?? null) === (input.source ?? null) &&
    (option.property ?? null) === (input.property ?? null)
  );
}

export function serviceFields(command: BillButtonCommand) {
  return (
    command.steps?.flatMap((step) => [
      ...Object.values(step.outputs),
      ...Object.values(step.inputs).flatMap((input) =>
        input.source && (input.kind === 'FIELD' || input.kind === 'SUM') ? [input.source] : [],
      ),
      ...(step.when ? [step.when.fieldId] : []),
    ]) ?? []
  );
}

export const iconLabels = {
  save: '保存',
  check: '确认',
  edit: '编辑',
  sync: '同步',
  delete: '删除',
  play: '执行',
};
export const positionNames = { edit: '编辑工具栏', list: '列表工具栏', row: '列表行' };

export function positionsOf(
  operation: BillButtonCommand['operation'],
): BillButtonCommand['positions'] {
  if (operation === 'custom') return ['edit', 'list', 'row'];
  if (operation === 'save' || operation === 'submit' || operation === 'validate') return ['edit'];
  return ['list', 'row'];
}

function absent(value: unknown): value is null | undefined {
  return value === null || value === undefined;
}

function validCondition(condition: BillButtonCommand['enabledWhen']) {
  return (
    absent(condition) ||
    (typeof condition === 'object' &&
      typeof condition.fieldId === 'string' &&
      ['EQ', 'NE', 'CONTAINS', 'EMPTY', 'NOT_EMPTY'].includes(condition.operator) &&
      (absent(condition.value) ||
        typeof condition.value === 'string' ||
        typeof condition.value === 'boolean'))
  );
}

function validInput(value: unknown) {
  if (typeof value !== 'object' || !value || Array.isArray(value)) return false;
  const input = value as Partial<BillActionInput>;
  if (!absent(input.property) && (input.kind !== 'FIELD' || typeof input.property !== 'string'))
    return false;
  if (input.kind === 'LITERAL')
    return (
      absent(input.source) &&
      (typeof input.literal === 'string' || typeof input.literal === 'boolean')
    );
  return (
    !!input.kind &&
    ['FIELD', 'SUM', 'OUTPUT', 'CONTEXT'].includes(input.kind) &&
    typeof input.source === 'string' &&
    absent(input.literal)
  );
}

export function isBillCommand(value: unknown): value is BillButtonCommand {
  if (typeof value !== 'object' || !value || Array.isArray(value)) return false;
  const item = value as Partial<BillButtonCommand>;
  if (
    !item.operation ||
    typeof item.operation !== 'string' ||
    !Object.hasOwn(commandNames, item.operation)
  )
    return false;
  const positions = positionsOf(item.operation);
  if (
    typeof item.id !== 'string' ||
    !/^[a-z][a-z0-9_]{0,29}$/.test(item.id) ||
    Object.hasOwn(Object.prototype, item.id) ||
    item.id === 'prototype' ||
    typeof item.name !== 'string' ||
    !item.name.trim() ||
    item.name.length > 40 ||
    typeof item.enabled !== 'boolean' ||
    (!absent(item.icon) &&
      (typeof item.icon !== 'string' || !Object.hasOwn(iconLabels, item.icon))) ||
    !Array.isArray(item.positions) ||
    !item.positions.length ||
    new Set(item.positions).size !== item.positions.length ||
    !item.positions.every((position) => positions.includes(position))
  )
    return false;
  if (item.operation !== 'custom')
    return (
      absent(item.handler) &&
      absent(item.bindings) &&
      absent(item.enabledWhen) &&
      absent(item.batchMode) &&
      absent(item.notifyAfterCommit) &&
      absent(item.steps)
    );
  if (!validCondition(item.enabledWhen)) return false;
  return (
    item.id !== 'print' &&
    !Object.hasOwn(commandNames, item.id) &&
    (absent(item.batchMode) ||
      (['EACH', 'GROUP'].includes(item.batchMode) && item.positions.includes('list'))) &&
    (absent(item.notifyAfterCommit) || typeof item.notifyAfterCommit === 'boolean') &&
    (absent(item.steps) ||
      (Array.isArray(item.steps) &&
        item.steps.length <= 16 &&
        item.steps.every(
          (step) =>
            step &&
            typeof step.id === 'string' &&
            /^[a-zA-Z0-9_-]{1,60}$/.test(step.id) &&
            validCondition(step.when) &&
            typeof step.handler === 'string' &&
            typeof step.entityId === 'string' &&
            step.inputs &&
            typeof step.inputs === 'object' &&
            !Array.isArray(step.inputs) &&
            step.outputs &&
            typeof step.outputs === 'object' &&
            !Array.isArray(step.outputs) &&
            Object.values(step.inputs).every(validInput) &&
            Object.values(step.outputs).every((output) => typeof output === 'string'),
        ))) &&
    typeof item.handler === 'string' &&
    !!item.handler &&
    typeof item.bindings === 'object' &&
    !!item.bindings &&
    !Array.isArray(item.bindings) &&
    Object.entries(item.bindings).every(
      ([key, field]) =>
        !Object.hasOwn(Object.prototype, key) && key !== 'prototype' && typeof field === 'string',
    )
  );
}

export function commandWritable(definition: BillDefinition, field: BillField) {
  return (
    acceptsDraftValue(field) &&
    definition.dataPolicy?.selfField !== field.id &&
    !isCalculatedField(definition, field.id)
  );
}

export function checkCommands(definition: BillDefinition, catalog: DesignCatalog) {
  const commands = definition.commands ?? [];
  if (commands.length > 32) return '最多配置32个操作入口';
  const ids = new Set<string>();
  const placed = new Set<string>();
  for (const command of commands) {
    if (!isBillCommand(command)) return '请检查操作编码、名称、显示位置和处理器';
    if (ids.has(command.id)) return '操作编码重复：' + command.id;
    ids.add(command.id);
    if (command.operation !== 'custom') {
      if (command.operation !== 'validate' && !definition.operations.includes(command.operation))
        return '请先启用“' + commandNames[command.operation] + '”操作';
      for (const position of command.positions) {
        const key = command.operation + ':' + position;
        if (placed.has(key))
          return positionNames[position] + '已绑定“' + commandNames[command.operation] + '”操作';
        placed.add(key);
      }
      continue;
    }
    if (definition.masterData) return '基础资料不能绑定单据自定义操作';
    if (command.enabledWhen) {
      const field = definition.entities[0]?.fields.find(
        (item) => item.id === command.enabledWhen!.fieldId,
      );
      if (!field) return '自定义操作条件引用的字段不存在';
      if (
        command.positions.some((position) => position !== 'edit') &&
        !(definition.listView
          ? definition.listView.columns.some((column) => column.path === field.id)
          : definition.listFields.includes(field.id))
      )
        return '请先将操作条件字段“' + field.name + '”加入列表';
    }
    const handler = catalog.commands?.find((item) => item.key === command.handler);
    if (!handler?.events.includes('command.execute')) return '操作处理器未部署：' + command.handler;
    if (Object.keys(command.bindings ?? {}).length !== handler.parameters.length)
      return '请完整配置“' + command.name + '”的参数';
    const targets = new Set<string>();
    for (const parameter of handler.parameters) {
      const field = commandFields(definition, command, parameter.key).find(
        (item) => item.id === command.bindings?.[parameter.key],
      );
      if (!field || !parameter.types.includes(field.type))
        return '请为“' + command.name + '”配置' + parameter.name;
      if (handler.writable.includes(parameter.key)) {
        if (targets.has(field.id) || !commandWritable(definition, field))
          return '不可回填受保护或重复字段：' + field.name;
        targets.add(field.id);
      }
    }
    const steps = new Set<string>();
    const consumed = new Set<string>();
    for (const [index, step] of (command.steps ?? []).entries()) {
      const service = catalog.commands?.find(
        (item) => item.key === step.handler && item.events.includes('command.service'),
      );
      const scope = definition.entities.find((item) => item.id === step.entityId);
      if (!service || !scope || steps.has(step.id)) return '请核对操作服务、步骤标识及运行实体';
      steps.add(step.id);
      if (step.when && !scope.fields.some((field) => field.id === step.when!.fieldId))
        return '服务执行条件字段不存在';
      if (command.handler === remainingPlanKey && !service.preparation)
        return '补齐交货计划只允许支持预览的服务';
      if (Object.keys(step.inputs).length !== service.parameters.length)
        return '请核对服务参数个数';
      for (const param of service.parameters) {
        const input = step.inputs[param.key];
        if (!input || (input.kind === 'LITERAL' ? absent(input.literal) : !input.source))
          return '请为“' + service.name + '”配置' + param.name;
        const options = serviceInputs(definition, command, catalog, step, index, param.types[0]!);
        if (!options.some((option) => matchesInput(option.input, input))) {
          if (input.kind === 'OUTPUT') return '服务只能引用同一实体已执行且类型匹配的前序输出';
          return '服务参数来源类型或执行范围不匹配：' + param.name;
        }
        if (input.kind === 'OUTPUT' && input.source) consumed.add(input.source.split('.')[0]!);
      }
      for (const [key, fieldId] of Object.entries(step.outputs)) {
        const field = scope.fields.find((item) => item.id === fieldId);
        if (
          !field ||
          !service.writable.includes(key) ||
          !service.parameters.some((item) => item.key === key && item.types.includes(field.type)) ||
          targets.has(fieldId) ||
          !commandWritable(definition, field)
        )
          return '服务输出字段缺失、不可写或重复回填';
        targets.add(fieldId);
      }
    }
    if (command.steps?.some((step) => !Object.keys(step.outputs).length && !consumed.has(step.id)))
      return '请为每个服务选择回填字段或在后续步骤使用其输出';
  }
}
