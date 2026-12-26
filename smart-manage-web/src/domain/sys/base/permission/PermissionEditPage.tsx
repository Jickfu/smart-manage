import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useMemo } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import ModalEditPage from '@/domain/common/page/edit/ModalEditPage';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { roleQueryKeys } from '@/domain/sys/base/role/queryKeys';
import { permissionApi } from './api';
import { ownerIds, permissionOwner } from './permissionOwner';
import { permissionAccess } from './permissions';
import { permissionQueryKeys } from './queryKeys';
import type { PermissionOwnerVO } from './types';
import { usePermissionOwnerSelector } from './usePermissionOwnerSelector';

interface Props {
  open: boolean;
  permissionId: string | null;
  catalog: readonly PermissionOwnerVO[];
  onClose: () => void;
  onSaved: () => void;
}

const PermissionEditPage = ({ open, permissionId, catalog, onClose, onSaved }: Props) => {
  const feedback = useOperationFeedback();
  const queryClient = useQueryClient();
  const isAddNew = permissionId === null;
  const { can } = usePermissionAccess(permissionAccess.prefix);
  const ownerRefSelector = usePermissionOwnerSelector(catalog);
  const detailQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: permissionQueryKeys.detail(permissionId),
    queryFn: () => permissionApi.detail(permissionId!),
    enabled: Boolean(open && permissionId),
    staleTime: 0,
  });
  const snapshot = useEditSnapshot(detailQuery.data);
  const detail = snapshot.data;
  const readOnly = !can(permissionAccess.permissions.save);
  const system = detail?.source === 'SYSTEM';
  const referenced = detail?.referenced === true;
  const fields = useMemo<EditField[]>(
    () => [
      {
        label: '编码',
        dataIndex: 'number',
        type: 'text',
        disabled: readOnly || !isAddNew,
        tooltip: '权限编码创建后不能修改',
        rules: [
          { required: true, whitespace: true, message: '编码不能为空' },
          { max: 255, message: '编码不能超过255个字符' },
          { pattern: /^[^*,\s]+$/, message: '权限编码不能含通配符、逗号或空白字符' },
        ],
      },
      {
        label: '名称',
        dataIndex: 'name',
        type: 'text',
        disabled: readOnly,
        rules: [
          { required: true, whitespace: true, message: '名称不能为空' },
          { max: 255, message: '名称不能超过255个字符' },
        ],
      },
      {
        label: '权限归属',
        dataIndex: 'owner',
        type: 'ref-selector',
        disabled: readOnly || system || referenced,
        tooltip: system
          ? '系统内置权限仅允许修改名称'
          : referenced
            ? '权限已被菜单或角色引用，请先解除引用再调整归属'
            : undefined,
        fullWidth: true,
        placeholder: '请选择应用级权限或具体功能',
        rules: [{ required: true, message: '请选择权限归属' }],
        refSelector: ownerRefSelector,
      },
    ],
    [isAddNew, ownerRefSelector, readOnly, referenced, system],
  );

  const initialValues = useMemo(
    () =>
      detail
        ? {
            number: detail.number ?? '',
            name: detail.name ?? '',
            owner: permissionOwner(detail),
          }
        : {},
    [detail],
  );

  const saveMutation = useCommandMutation({
    mutationFn: async (values: Record<string, unknown>) => {
      const owner = values.owner as ReturnType<typeof permissionOwner>;
      await permissionApi.save({
        id: permissionId ?? undefined,
        version: detail?.version,
        name: (values.name as string).trim(),
        number: (values.number as string).trim(),
        ...ownerIds(owner),
      });
    },
    onSuccess: async () => {
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: permissionQueryKeys.all }),
        queryClient.invalidateQueries({ queryKey: roleQueryKeys.permissionWorkspaces() }),
        queryClient.invalidateQueries({ queryKey: ['authorization-query'] }),
      ]);
      feedback.success(isAddNew ? '新增成功' : '保存成功');
      onSaved();
    },
  });

  return (
    <ModalEditPage
      access={permissionAccess}
      title="权限定义"
      open={open}
      onClose={onClose}
      fields={fields}
      snapshot={snapshot}
      initialValues={initialValues}
      onSave={saveMutation.mutateAsync}
      saving={saveMutation.isPending}
      loading={isInitialQueryPending(detailQuery)}
      error={getBlockingQueryError(detailQuery) as Error | null}
      onRetry={() => detailQuery.refetch()}
    />
  );
};

export default PermissionEditPage;
