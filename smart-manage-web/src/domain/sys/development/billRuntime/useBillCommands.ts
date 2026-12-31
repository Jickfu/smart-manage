import { useQueryClient } from '@tanstack/react-query';
import { isStandardBillEditable } from '@/domain/common/bill/billStatus';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import type { PermissionAction } from '@/domain/common/page/access/access';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import { invalidateRelatedBills } from '../billConversion/runtime/queryKeys';
import { billApi } from './api';
import { billQueryKeys } from './queryKeys';
import { matches } from './fieldRules';
import { allowsRowAction } from './rowActions';
import { commandLabel } from './commandButtons';
import type { BillButtonCommand, BillRecord, PublishedBill } from './types';

export type OperationEvent = (
  event: 'buttonClick' | 'beforeOperation' | 'afterOperation',
  operation: string,
  records: BillRecord[],
) => boolean;

/** 自定义操作只对服务器上同一版暂存单执行。编辑中不提交未保存输入，也不带入处理器或参数。 */
export function useBillCommands(
  published: PublishedBill,
  blocked: boolean,
  notify: OperationEvent,
  clear?: () => void,
) {
  const client = useQueryClient();
  const confirm = useOperationConfirm();
  const { definition, orgId, publishedVersion, permissions } = published;
  const revision = { objectKey: definition.objectKey, publishedVersion, expectedOrgId: orgId };
  const mutation = useCommandMutation({
    mutationFn: ({ record, command }: { record: BillRecord; command: BillButtonCommand }) =>
      billApi.execute(revision, record, command.id),
    successMessage: ({ command }) => command.name + '成功',
    onSuccess: (_id, { record, command }) => {
      notify('afterOperation', command.id, [record]);
      clear?.();
      invalidateRelatedBills(client);
      return refreshEditQueries(client, [
        billQueryKeys.lists(definition.objectKey),
        billQueryKeys.detail(revision, record.id),
      ]);
    },
  });
  function action(command: BillButtonCommand, record?: BillRecord): PermissionAction | undefined {
    const key = 'command_' + command.id;
    if (
      command.operation !== 'custom' ||
      !permissions.includes(key) ||
      !permissions.includes('save') ||
      !permissions.includes('detail')
    )
      return;
    const disabled =
      blocked ||
      mutation.isPending ||
      !record ||
      !allowsRowAction(record, 'save') ||
      !isStandardBillEditable(record.billStatus) ||
      (!!command.enabledWhen &&
        !matches(command.enabledWhen, definition.entities[0]!, record.values));
    return {
      key,
      label: commandLabel(command),
      disabled,
      loading:
        mutation.isPending &&
        mutation.variables.record.id === record?.id &&
        mutation.variables.command.id === command.id,
      onClick: () => {
        if (disabled || !record || !notify('buttonClick', command.id, [record])) return;
        void confirm({
          type: 'normal',
          title: command.name,
          description: '确定对“' + record.number + '”执行“' + command.name + '”吗？',
          onConfirm: async () => {
            if (notify('beforeOperation', command.id, [record]))
              await mutation.mutateAsync({ record, command });
          },
        });
      },
    };
  }
  return { action, pending: mutation.isPending };
}
