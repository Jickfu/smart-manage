import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useMemo } from 'react';
import { useQuery } from '@tanstack/react-query';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useEditSavePostCommit } from '@/domain/common/page/edit/useEditSavePostCommit';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import EditPage from '@/domain/common/page/edit/EditPage';
import { editFormSection } from '@/domain/common/page/edit/editPageSection';
import { OperationType } from '@/domain/common/page/types';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { roleApi } from './api';
import { roleAccess } from './permissions';
import { roleQueryKeys } from './queryKeys';
import { userQueryKeys } from '../user/queryKeys';
import type { PageComponentProps } from '@/domain/common/page/types';

const fields: EditField[] = [
  {
    label: '编码',
    dataIndex: 'number',
    type: 'text',
    rules: [{ required: true, message: '编码不能为空' }],
  },
  {
    label: '名称',
    dataIndex: 'name',
    type: 'text',
    rules: [{ required: true, message: '名称不能为空' }],
  },
  {
    label: '描述',
    dataIndex: 'description',
    type: 'textarea',
    fullWidth: true,
  },
];

/** 角色编辑页只维护角色资料，权限关系由专用分配页面处理。 */
const RoleEditPage = (props: PageComponentProps) => {
  const { appNumber, tabKey, operationType, billId } = props;
  const access = usePermissionAccess(roleAccess.prefix);
  const canView = access.can(roleAccess.permissions.detail);
  const canSave = access.can(roleAccess.permissions.save);
  const { isAddNew, afterSave, exit, savedWithoutDetail } = useEditSavePostCommit(
    props,
    (savedId) => [
      roleQueryKeys.lists(),
      roleQueryKeys.defaultRole(),
      roleQueryKeys.detail(savedId),
      roleQueryKeys.permissionWorkspace(savedId),
      roleQueryKeys.dataScopeWorkspace(savedId),
      userQueryKeys.roleAssignmentWorkspaces(),
      ['authorization-query'],
    ],
    canView,
  );
  const detailQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: roleQueryKeys.detail(billId),
    queryFn: () => roleApi.detail(billId!),
    enabled: Boolean(billId) && canView,
  });
  const snapshot = useEditSnapshot(detailQuery.data);
  const detail = snapshot.data;
  const initialValues = useMemo(
    () =>
      detail
        ? {
            number: detail.number ?? '',
            name: detail.name ?? '',
            description: detail.description ?? '',
          }
        : {},
    [detail],
  );
  const saveMutation = useCommandMutation({
    mutationFn: async (values: Record<string, unknown>) => {
      const name = (values.name as string).trim();
      const savedId = await roleApi.save({
        id: billId ?? undefined,
        version: detail?.version,
        name,
        number: (values.number as string).trim(),
        description: String(values.description ?? '').trim(),
      });
      return savedId;
    },
    onSuccess: (savedId) => afterSave(savedId),
  });
  if (savedWithoutDetail) return null;
  const denied = !access.loading && !(isAddNew ? canSave : canView);
  const accessError =
    access.error ??
    (denied ? new Error(isAddNew ? '没有新增角色的权限' : '没有查看角色的权限') : null);

  return (
    <EditPage
      snapshot={snapshot}
      access={roleAccess}
      title="角色"
      sections={[editFormSection('basic', '基本信息', fields)]}
      initialValues={initialValues}
      operationType={canSave ? (operationType ?? OperationType.EDIT) : OperationType.VIEW}
      closeGuard={{ appNumber, tabKey }}
      saveBlocked={!canSave}
      loading={access.loading || isInitialQueryPending(detailQuery)}
      error={accessError ?? getBlockingQueryError(detailQuery)}
      onRetry={() => (accessError ? access.refetch() : detailQuery.refetch())}
      onSave={async (values) => {
        await saveMutation.mutateAsync(values);
      }}
      saving={saveMutation.isPending}
      onExit={exit}
    />
  );
};

export default RoleEditPage;
