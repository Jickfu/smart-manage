import { createAccessDeniedError } from '@/domain/common/page/access/access';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useMemo } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import { appQueryKeys } from '../app/queryKeys';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import ModalEditPage from '@/domain/common/page/edit/ModalEditPage';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { domainApi } from './api';
import { domainAccess } from './permissions';
import { domainQueryKeys } from './queryKeys';

interface Props {
  open: boolean;
  domainId: string | null;
  onClose: () => void;
}

/** 领域编辑字段定义 */
const createFields = (isAddNew: boolean): EditField[] => [
  {
    label: '编码',
    dataIndex: 'number',
    disabled: !isAddNew,
    type: 'text',
    rules: [{ required: true, message: '编码不能为空' }],
  },
  {
    label: '名称',
    dataIndex: 'name',
    type: 'text',
    rules: [{ required: true, message: '名称不能为空' }],
  },
  { label: '排序', dataIndex: 'seq', type: 'number' },
];

/** 领域编辑弹框 */
const DomainEditPage = ({ open, domainId, onClose }: Props) => {
  const access = usePermissionAccess(domainAccess.prefix);
  const canView = access.can(domainAccess.permissions.detail);
  const canSave = access.can(domainAccess.permissions.save);
  const queryClient = useQueryClient();
  const isAddNew = domainId === null;

  const detailQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: domainQueryKeys.detail(domainId),
    queryFn: () => domainApi.detail(domainId!),
    enabled: Boolean(open && domainId && canView),
    staleTime: 0,
  });

  const snapshot = useEditSnapshot(detailQuery.data);
  const detail = snapshot.data;

  const close = () => {
    onClose();
    // 关窗时丢弃这条记录的旧版本，下次打开必须先读到新详情。
    if (domainId) {
      queryClient.removeQueries({ queryKey: domainQueryKeys.detail(domainId), exact: true });
    }
  };

  // Form 初始值，从详情数据派生
  const initialValues = useMemo(() => {
    if (!detail) return {};
    return {
      number: detail.number ?? '',
      name: detail.name ?? '',
      seq: detail.seq ?? undefined,
    };
  }, [detail]);

  const saveMutation = useCommandMutation({
    mutationFn: (values: Record<string, unknown>) =>
      domainApi
        .save({
          id: domainId ?? undefined,
          version: detail?.version,
          name: (values.name as string).trim(),
          number: (values.number as string).trim(),
          seq: (values.seq as number) ?? 0,
        })
        .then(() => undefined),
    successMessage: isAddNew ? '新增成功' : '保存成功',
    onSuccess: async () => {
      close();
      // 应用列表、工作台和选择器均展示领域名称，领域更名后同步刷新。
      await refreshEditQueries(queryClient, [
        domainQueryKeys.lists(),
        appQueryKeys.all,
        ['ref-selector', 'sys-domain'],
      ]);
    },
  });

  const fields = useMemo(() => createFields(isAddNew), [isAddNew]);
  const denied = !access.loading && !(isAddNew ? canSave : canView);
  const accessError =
    access.error ?? (denied ? createAccessDeniedError('没有访问此领域的权限') : null);
  return (
    <ModalEditPage
      access={domainAccess}
      title="领域"
      open={open}
      onClose={close}
      fields={fields}
      snapshot={snapshot}
      initialValues={initialValues}
      onSave={saveMutation.mutateAsync}
      saving={saveMutation.isPending}
      readOnly={!canSave}
      loading={access.loading || isInitialQueryPending(detailQuery)}
      error={accessError ?? getBlockingQueryError(detailQuery)}
      onRetry={() => (accessError ? access.refetch() : detailQuery.refetch())}
    />
  );
};

export default DomainEditPage;
