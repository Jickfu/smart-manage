import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useQuery } from '@tanstack/react-query';
import { useMemo } from 'react';
import EditPage from '@/domain/common/page/edit/EditPage';
import { editFormSection } from '@/domain/common/page/edit/editPageSection';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { sqlApi } from './api';
import { sqlQueryKeys } from './queryKeys';

const fields: EditField[] = [
  { label: '日志 ID', dataIndex: 'id', type: 'text' },
  { label: '请求标识', dataIndex: 'requestId', type: 'text' },
  { label: '结果截断', dataIndex: 'truncated', type: 'text' },
  { label: '结果类型', dataIndex: 'resultType', type: 'text' },
  { label: '展示行数', dataIndex: 'returnedRows', type: 'number' },
  { label: '影响/查询行数', dataIndex: 'rowCount', type: 'number' },
  { label: '执行耗时（ms）', dataIndex: 'executeDuration', type: 'number' },
  { label: '执行人', dataIndex: 'createName', type: 'text' },
  { label: '执行 IP', dataIndex: 'createIp', type: 'text' },
  { label: '执行时间', dataIndex: 'createTime', type: 'datetime' },
  { label: 'SQL', dataIndex: 'sqlText', type: 'textarea', fullWidth: true },
  { label: '错误信息', dataIndex: 'errorMessage', type: 'textarea', fullWidth: true },
];

export default function SqlLogDetailPage(props: PageComponentProps) {
  const feedback = useOperationFeedback();
  const createTime = props.context?.createTime;
  const query = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: sqlQueryKeys.logDetail(props.billId, createTime),
    queryFn: () => sqlApi.detail(props.billId!, createTime!),
    enabled: Boolean(props.billId && createTime),
  });
  const initialValues = useMemo(
    () => (query.data ? { ...query.data, truncated: query.data.truncated ? '是' : '否' } : {}),
    [query.data],
  );
  const handleCopySql = async () => {
    const sqlText = query.data?.sqlText;
    if (!sqlText) return;
    try {
      await navigator.clipboard.writeText(sqlText);
      feedback.success('SQL 已复制');
    } catch {
      feedback.error('复制失败，请检查浏览器剪贴板权限');
    }
  };
  return (
    <EditPage
      title="SQL 执行记录"
      sections={[editFormSection('basic', '基本信息', fields)]}
      initialValues={initialValues}
      operationType={OperationType.VIEW}
      loading={query.isLoading}
      error={getBlockingQueryError(query) as Error | null}
      onRetry={() => query.refetch()}
      headerActions={[
        {
          key: 'copySql',
          label: '复制 SQL',
          disabled: !query.data?.sqlText,
          onClick: handleCopySql,
        },
        { builtin: 'exit' },
      ]}
      onExit={() => useWorkbenchStore.getState().removeContentTab(props.appNumber, props.tabKey)}
    />
  );
}
