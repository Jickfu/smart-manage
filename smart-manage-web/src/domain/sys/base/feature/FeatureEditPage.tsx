import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useMemo } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import ModalEditPage from '@/domain/common/page/edit/ModalEditPage';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { menuQueryKeys } from '../menu/queryKeys';
import { permissionQueryKeys } from '../permission/queryKeys';
import { roleQueryKeys } from '../role/queryKeys';
import { sysParamQueryKeys } from '../sysParam/queryKeys';
import { featureApi } from './api';
import { featureSourceLabels } from './types';
import { FeatureUsagePanel } from './FeatureUsagePanel';
import { featureAccess } from './permissions';
import { featureQueryKeys } from './queryKeys';

interface Props {
  appNumber: string;
  open: boolean;
  featureId: string | null;
  onClose: () => void;
}

const FeatureEditPage = ({ appNumber, open, featureId, onClose }: Props) => {
  const feedback = useOperationFeedback();
  const queryClient = useQueryClient();
  const { can, loading: permissionLoading } = usePermissionAccess(featureAccess.prefix);
  const canReadDataObjects = can(featureAccess.permissions.dataObjects);
  const readOnly = !can(featureAccess.permissions.save);
  const query = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: featureQueryKeys.detail(featureId),
    queryFn: () => featureApi.detail(featureId!),
    enabled: Boolean(open && featureId && can(featureAccess.permissions.detail)),
    staleTime: 0,
  });
  const snapshot = useEditSnapshot(query.data);
  const detail = snapshot.data;
  const detailError = getBlockingQueryError(query);
  const initialValues = useMemo(
    () => (detail ? { ...detail, source: featureSourceLabels[detail.source] } : undefined),
    [detail],
  );
  const fields = useMemo<EditField[]>(
    () => [
      {
        label: '功能键',
        dataIndex: 'featureKey',
        type: 'text',
        disabled: true,
        columnSpan: 2,
      },
      { label: '所属应用', dataIndex: 'appName', type: 'text', disabled: true },
      { label: '来源', dataIndex: 'source', type: 'text', disabled: true },
      { label: '默认名称', dataIndex: 'defaultName', type: 'text', disabled: true },
      { label: '默认排序', dataIndex: 'defaultSeq', type: 'number', disabled: true },
      {
        label: '自定义名称',
        dataIndex: 'customName',
        type: 'text',
        placeholder: '留空使用默认名称',
        rules: [{ max: 100, message: '自定义名称不能超过100个字符' }],
      },
      {
        label: '自定义排序',
        dataIndex: 'customSeq',
        type: 'number',
        placeholder: '留空使用默认排序',
        precision: 0,
        min: -2147483648,
        max: 2147483647,
      },
      {
        label: '目录可见',
        dataIndex: 'visible',
        type: 'switch',
        tooltip: '隐藏后不在功能筛选树和新增菜单候选中展示，不影响已有菜单和授权。',
      },
      {
        label: '描述',
        dataIndex: 'description',
        type: 'textarea',
        rows: 2,
        columnSpan: 3,
        rules: [{ max: 500, message: '描述不能超过500个字符' }],
      },
      {
        label: '使用情况',
        dataIndex: 'usage',
        type: 'custom',
        fullWidth: true,
        content: open && detail && !detailError && (
          <FeatureUsagePanel
            key={detail.id}
            appNumber={appNumber}
            feature={detail}
            canReadDataObjects={canReadDataObjects}
            editing={snapshot.editing}
            onClose={onClose}
          />
        ),
      },
    ],
    [appNumber, canReadDataObjects, detail, detailError, onClose, open, snapshot.editing],
  );
  const saveMutation = useCommandMutation({
    mutationFn: async (values: Record<string, unknown>) => {
      if (!detail || readOnly) return;
      await featureApi.save({
        id: detail.id,
        version: detail.version,
        customName: values.customName as string | undefined,
        customSeq: values.customSeq as number | undefined,
        description: values.description as string | undefined,
        visible: Boolean(values.visible),
      });
      // 名称、排序和可见性还参与其他模块的目录、引用选择及授权回显。
      try {
        await refreshEditQueries(queryClient, [
          featureQueryKeys.all,
          menuQueryKeys.details(),
          permissionQueryKeys.all,
          sysParamQueryKeys.all,
          roleQueryKeys.permissionWorkspaces(),
          ['authorization-query'],
          ['ref-selector', ['sys-menu-feature']],
          ['ref-selector', ['sys-param-feature']],
          ['ref-selector', ['sys-permission-owner']],
        ]);
        feedback.success('保存成功');
      } catch {
        feedback.warning('保存已成功，但页面数据刷新失败');
      }
      onClose();
    },
  });
  return (
    <ModalEditPage
      title="功能"
      readOnly={readOnly}
      open={open}
      onClose={onClose}
      fields={fields}
      snapshot={snapshot}
      initialValues={initialValues}
      onSave={saveMutation.mutateAsync}
      saving={saveMutation.isPending}
      error={detailError}
      onRetry={() => query.refetch()}
      loading={permissionLoading || isInitialQueryPending(query)}
      width={1100}
      maxColumns={4}
      access={featureAccess}
    />
  );
};

export default FeatureEditPage;
