import { useQueryClient } from '@tanstack/react-query';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import type { PermissionAction } from '@/domain/common/page/access/access';
import { billApi } from './api';
import { masterDataRefreshKeys } from './queryKeys';
import type { BillRecord, PublishedBill } from './types';

export function useMasterActions(
  published: PublishedBill,
  selected: BillRecord | undefined,
  blocked: boolean,
  clear: () => void,
) {
  const client = useQueryClient();
  const confirm = useOperationConfirm();
  const { definition, permissions, publishedVersion, orgId } = published;
  const { objectKey } = definition;
  const revision = { objectKey, publishedVersion };
  const mutation = useCommandMutation({
    mutationFn: ({ record, enabled }: { record: BillRecord; enabled: boolean }) =>
      billApi.setEnabled({ ...revision, expectedOrgId: orgId }, record, enabled),
    successMessage: ({ enabled }) => (enabled ? '启用成功' : '停用成功'),
    onSuccess: () => {
      clear();
      return refreshEditQueries(client, masterDataRefreshKeys());
    },
  });
  const actions: PermissionAction[] = [];
  if (!definition.masterData) return actions;
  for (const key of ['enable', 'disable']) {
    if (!definition.operations.includes(key) || !permissions.includes(key)) continue;
    const enabled = key === 'enable';
    const label = enabled ? '启用' : '停用';
    const disabled = blocked || mutation.isPending || !selected || selected.enabled === enabled;
    actions.push({
      key,
      label,
      disabled,
      loading: mutation.isPending && mutation.variables.enabled === enabled,
      onClick: () => {
        if (!selected || disabled) return;
        void confirm({
          type: enabled ? 'normal' : 'warning',
          title: label + definition.name,
          description:
            '确定' + label + '“' + selected.number + ' · ' + selected.values.name + '”吗？',
          onConfirm: () => mutation.mutateAsync({ record: selected, enabled }),
        });
      },
    });
  }
  return actions;
}
