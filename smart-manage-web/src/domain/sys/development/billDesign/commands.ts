import { isCalculatedField } from '../billRuntime/billValues';
import type { BillButtonCommand, BillDefinition, BillField } from '../billRuntime/types';
import { acceptsDraftValue } from './designOptions';
import type { DesignCatalog } from './types';

export const commandNames = {
  save: '保存',
  submit: '提交',
  delete: '删除',
  enable: '启用',
  disable: '停用',
  custom: '自定义操作',
  validate: '校验表单',
};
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
    (item.icon != null &&
      (typeof item.icon !== 'string' || !Object.hasOwn(iconLabels, item.icon))) ||
    !Array.isArray(item.positions) ||
    !item.positions.length ||
    new Set(item.positions).size !== item.positions.length ||
    !item.positions.every((position) => positions.includes(position))
  )
    return false;
  if (item.operation !== 'custom')
    return item.handler == null && item.bindings == null && item.enabledWhen == null;
  if (item.enabledWhen != null) {
    const condition = item.enabledWhen;
    if (
      typeof condition !== 'object' ||
      typeof condition.fieldId !== 'string' ||
      !['EQ', 'NE', 'CONTAINS', 'EMPTY', 'NOT_EMPTY'].includes(condition.operator) ||
      (condition.value != null &&
        typeof condition.value !== 'string' &&
        typeof condition.value !== 'boolean')
    )
      return false;
  }
  return (
    !Object.hasOwn(commandNames, item.id) &&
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
    if (!handler) return '操作处理器未部署：' + command.handler;
    if (Object.keys(command.bindings ?? {}).length !== handler.parameters.length)
      return '请完整配置“' + command.name + '”的参数';
    const targets = new Set<string>();
    for (const parameter of handler.parameters) {
      const field = definition.entities[0]?.fields.find(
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
  }
}
