import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useMemo } from 'react';
import { useQuery } from '@tanstack/react-query';
import EditPage from '@/domain/common/page/edit/EditPage';
import { editFormSection } from '@/domain/common/page/edit/editPageSection';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { executionApi } from './api';
import { executionStatusOptions } from './types';
import { executionQueryKeys } from './queryKeys';

const fields: EditField[] = [
  { label: '执行实例 ID', dataIndex: 'id', type: 'readonly' },
  { label: '任务 ID', dataIndex: 'jobId', type: 'readonly' },
  { label: '任务名称', dataIndex: 'jobName', type: 'text', columnSpan: 2 },
  { label: '执行时所属领域', dataIndex: 'domainName', type: 'text' },
  { label: '执行时所属应用', dataIndex: 'appName', type: 'text' },
  {
    label: '状态',
    dataIndex: 'status',
    type: 'select',
    options: executionStatusOptions,
  },
  { label: '耗时（毫秒）', dataIndex: 'durationMs', type: 'number' },
  { label: '开始时间', dataIndex: 'startTime', type: 'datetime' },
  { label: '结束时间', dataIndex: 'endTime', type: 'datetime' },
  { label: 'Trace ID', dataIndex: 'traceId', type: 'readonly', columnSpan: 2 },
  { label: '调度节点 ID', dataIndex: 'instanceId', type: 'readonly', columnSpan: 2 },
  { label: '触发实例 ID', dataIndex: 'fireInstanceId', type: 'readonly', columnSpan: 2 },
  { label: '错误信息', dataIndex: 'errorMessage', type: 'textarea', fullWidth: true },
];

const ExecutionDetailPage = (props: PageComponentProps) => {
  const startTime = props.context?.startTime;
  const detailQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: executionQueryKeys.detail(props.billId, startTime),
    queryFn: () => executionApi.detail(props.billId!, startTime!),
    enabled: Boolean(props.billId && startTime),
  });
  const initialValues = useMemo(() => ({ ...detailQuery.data }), [detailQuery.data]);

  return (
    <EditPage
      title="执行记录"
      sections={[editFormSection('basic', '基本信息', fields)]}
      initialValues={initialValues}
      operationType={OperationType.VIEW}
      loading={detailQuery.isLoading}
      error={getBlockingQueryError(detailQuery) as Error | null}
      onRetry={() => detailQuery.refetch()}
      onExit={() => useWorkbenchStore.getState().removeContentTab(props.appNumber, props.tabKey)}
    />
  );
};

export default ExecutionDetailPage;
