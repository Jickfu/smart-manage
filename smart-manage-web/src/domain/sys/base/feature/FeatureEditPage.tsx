import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useMemo } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import ModalEditPage from '@/domain/common/page/edit/ModalEditPage';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { featureApi } from './api';
import { featureSourceLabels } from './types';
import { FeatureDataObjectTable } from './FeatureDataObjectTable';
import { featureAccess } from './permissions';
import { featureQueryKeys } from './queryKeys';

interface Props {
  open: boolean;
  featureId: string | null;
  onClose: () => void;
}

const FeatureEditPage = ({ open, featureId, onClose }: Props) => {
  const feedback = useOperationFeedback();
  const queryClient = useQueryClient();
  const { can, loading: permissionLoading } = usePermissionAccess(featureAccess.prefix);
  const canReadDataObjects = can(featureAccess.permissions.dataObjects);
  const query = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: featureQueryKeys.detail(featureId),
    queryFn: () => featureApi.detail(featureId!),
    enabled: Boolean(open && featureId),
  });
  const dataObjectQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: featureQueryKeys.dataObjects(featureId),
    queryFn: () => featureApi.dataObjects(featureId!),
    enabled: Boolean(open && featureId && canReadDataObjects),
  });
  const snapshot = useEditSnapshot(query.data);
  const detail = snapshot.data;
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
        columnSpan: canReadDataObjects ? 2 : undefined,
      },
      { label: '所属应用', dataIndex: 'appName', type: 'text', disabled: true },
      { label: '来源', dataIndex: 'source', type: 'text', disabled: true },
      { label: '默认名称', dataIndex: 'defaultName', type: 'text', disabled: true },
      { label: '默认排序', dataIndex: 'defaultSeq', type: 'number', disabled: true },
      { label: '目录可见', dataIndex: 'visible', type: 'switch' },
      {
        label: '自定义名称',
        dataIndex: 'customName',
        type: 'text',
        placeholder: '留空使用默认名称',
      },
      {
        label: '自定义排序',
        dataIndex: 'customSeq',
        type: 'number',
        placeholder: '留空使用默认排序',
      },
      { label: '描述', dataIndex: 'description', type: 'textarea', fullWidth: true },
      ...(canReadDataObjects
        ? [
            {
              label: '关联数据对象',
              dataIndex: 'dataObjects',
              type: 'custom' as const,
              fullWidth: true,
              content: <FeatureDataObjectTable entries={dataObjectQuery.data ?? []} />,
            },
          ]
        : []),
    ],
    [canReadDataObjects, dataObjectQuery.data],
  );
  const saveMutation = useCommandMutation({
    mutationFn: async (values: Record<string, unknown>) => {
      if (!detail) return;
      await featureApi.save({
        id: detail.id,
        version: detail.version,
        customName: values.customName as string | undefined,
        customSeq: values.customSeq as number | undefined,
        description: values.description as string | undefined,
        visible: Boolean(values.visible),
      });
      await queryClient.invalidateQueries({ queryKey: featureQueryKeys.all });
      feedback.success('保存成功');
      onClose();
    },
  });
  return (
    <ModalEditPage
      title="功能"
      open={open}
      onClose={onClose}
      fields={fields}
      snapshot={snapshot}
      initialValues={initialValues}
      onSave={saveMutation.mutateAsync}
      saving={saveMutation.isPending}
      error={
        (getBlockingQueryError(query) ?? getBlockingQueryError(dataObjectQuery)) as Error | null
      }
      onRetry={() =>
        Promise.all([query.refetch(), ...(canReadDataObjects ? [dataObjectQuery.refetch()] : [])])
      }
      loading={permissionLoading || isInitialQueryPending(query, dataObjectQuery)}
      width={canReadDataObjects ? 900 : undefined}
      maxColumns={canReadDataObjects ? 4 : 2}
      access={featureAccess}
    />
  );
};

export default FeatureEditPage;
