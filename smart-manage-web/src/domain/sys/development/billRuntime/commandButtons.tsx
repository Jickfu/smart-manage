import { Space } from 'antd';
import SaveOutlined from '@ant-design/icons/SaveOutlined';
import CheckOutlined from '@ant-design/icons/CheckOutlined';
import EditOutlined from '@ant-design/icons/EditOutlined';
import SyncOutlined from '@ant-design/icons/SyncOutlined';
import DeleteOutlined from '@ant-design/icons/DeleteOutlined';
import PlayCircleOutlined from '@ant-design/icons/PlayCircleOutlined';
import type { PermissionAction } from '@/domain/common/page/access/access';
import type { BillButtonCommand, BillDefinition } from './types';

const icons = {
  save: SaveOutlined,
  check: CheckOutlined,
  edit: EditOutlined,
  sync: SyncOutlined,
  delete: DeleteOutlined,
  play: PlayCircleOutlined,
};
export function commandLabel(command?: BillButtonCommand) {
  if (!command) return;
  const Icon = command.icon && icons[command.icon];
  return Icon ? (
    <Space size={4}>
      <Icon />
      {command.name}
    </Space>
  ) : (
    command.name
  );
}
export function commandsAt(
  definition: BillDefinition,
  position: BillButtonCommand['positions'][number],
) {
  return (definition.commands ?? []).filter(
    (item) => item.enabled !== false && item.positions.includes(position),
  );
}

/** 标准入口沿用底座的授权、状态与业务处理。自定义入口也只能展示后端授权的动作。 */
export function arrangeActions(
  commands: BillButtonCommand[],
  standard: PermissionAction[],
  custom: (command: BillButtonCommand) => PermissionAction | undefined,
) {
  return commands.flatMap((command) => {
    const action =
      command.operation === 'custom'
        ? custom(command)
        : standard.find((item) => item.key === command.operation);
    return action ? [{ ...action, label: commandLabel(command) }] : [];
  });
}
