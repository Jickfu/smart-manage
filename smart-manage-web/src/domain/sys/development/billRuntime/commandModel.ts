import type { BillButtonCommand, BillDefinition } from './types';

export const commandNames = {
  save: '保存',
  submit: '提交',
  delete: '删除',
  enable: '启用',
  disable: '停用',
  custom: '自定义操作',
  validate: '校验表单',
};

export function commandsAt(
  definition: BillDefinition,
  position: BillButtonCommand['positions'][number],
) {
  return (definition.commands ?? []).filter(
    (item) => item.enabled !== false && item.positions.includes(position),
  );
}

type EditCommand = { key: string; name: string } & (
  | { operation: 'save' | 'submit' | 'validate' | 'exit'; command?: BillButtonCommand }
  | { operation: 'custom'; command: BillButtonCommand }
);

/** 设计、预览和运行共用入口顺序。是否有权执行、是否可编辑，由真实页面按最新状态判断。 */
export function editCommands(definition: BillDefinition): EditCommand[] {
  const buttons: EditCommand[] = [];
  for (const command of commandsAt(definition, 'edit')) {
    const { operation, name } = command;
    if (operation === 'custom')
      buttons.push({ key: 'command_' + command.id, name, operation, command });
    else if (operation === 'validate' || operation === 'save' || operation === 'submit') {
      if (operation === 'validate' || definition.operations.includes(operation))
        buttons.push({ key: operation, name, operation, command });
    }
  }
  // 未单独配置或停用标准按钮时恢复原入口，默认保存居首，默认提交紧跟保存。
  if (definition.operations.includes('save') && !buttons.some((item) => item.operation === 'save'))
    buttons.unshift({ key: 'save', name: commandNames.save, operation: 'save' });
  if (
    definition.operations.includes('submit') &&
    !buttons.some((item) => item.operation === 'submit')
  ) {
    const afterSave = buttons.findIndex((item) => item.operation === 'save') + 1;
    buttons.splice(afterSave, 0, { key: 'submit', name: commandNames.submit, operation: 'submit' });
  }
  buttons.push({ key: 'exit', name: '退出', operation: 'exit' });
  return buttons;
}
