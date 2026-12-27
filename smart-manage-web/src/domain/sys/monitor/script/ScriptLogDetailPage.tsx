import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useQuery } from '@tanstack/react-query';
import { useMemo } from 'react';
import EditPage from '@/domain/common/page/edit/EditPage';
import { editFormSection } from '@/domain/common/page/edit/editPageSection';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import type { PageComponentProps } from '@/domain/common/page/types';
import { OperationType } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { scriptApi } from './api';
import { scriptQueryKeys } from './queryKeys';
import { scriptModeLabels, scriptResultLabels, scriptStatusLabels } from './types';

const fields: EditField[] = [
  { label: '日志 ID', dataIndex: 'id', type: 'text' },
  { label: '请求标识', dataIndex: 'requestId', type: 'text' },
  { label: '输出截断', dataIndex: 'truncated', type: 'text' },
  { label: '关联脚本', dataIndex: 'scriptName', type: 'text' },
  { label: '执行状态', dataIndex: 'executeStatus', type: 'text' },
  { label: '执行模式', dataIndex: 'transactionMode', type: 'text' },
  { label: '事务结果', dataIndex: 'transactionResult', type: 'text' },
  { label: '执行耗时（ms）', dataIndex: 'executeDuration', type: 'number' },
  { label: '执行人', dataIndex: 'createName', type: 'text' },
  { label: '执行 IP', dataIndex: 'createIp', type: 'text' },
  { label: '执行时间', dataIndex: 'createTime', type: 'datetime' },
  { label: '脚本快照', dataIndex: 'scriptContent', type: 'textarea', fullWidth: true },
  { label: '输出', dataIndex: 'output', type: 'textarea', fullWidth: true },
  { label: '错误信息', dataIndex: 'errorMessage', type: 'textarea', fullWidth: true },
];

export default function ScriptLogDetailPage(props: PageComponentProps) {
  const feedback = useOperationFeedback();
  const createTime = props.context?.createTime;
  const query = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: scriptQueryKeys.logDetail(props.billId, createTime),
    queryFn: () => scriptApi.logDetail(props.billId!, createTime!),
    enabled: Boolean(props.billId && createTime),
  });
  const initialValues = useMemo(() => {
    const data = query.data;
    if (!data) return {};
    const pending = data.executeStatus === 'PENDING';
    const truncation = data.truncated ? '是' : '否';
    return {
      ...data,
      executeDuration: pending ? undefined : data.executeDuration,
      truncated: pending ? '待核实' : truncation,
      executeStatus: scriptStatusLabels[data.executeStatus],
      transactionMode: scriptModeLabels[data.transactionMode],
      transactionResult: scriptResultLabels[data.transactionResult],
    };
  }, [query.data]);
  const copy = async (text: string | undefined, successMessage: string) => {
    if (!text) return;
    try {
      await navigator.clipboard.writeText(text);
      feedback.success(successMessage);
    } catch {
      feedback.error('复制失败，请检查浏览器剪贴板权限');
    }
  };
  return (
    <EditPage
      title="脚本执行记录"
      sections={[editFormSection('basic', '基本信息', fields)]}
      initialValues={initialValues}
      operationType={OperationType.VIEW}
      loading={query.isLoading}
      error={getBlockingQueryError(query) as Error | null}
      onRetry={() => query.refetch()}
      headerActions={[
        {
          key: 'refresh',
          label: '刷新记录',
          disabled: query.isFetching,
          onClick: () => void query.refetch(),
        },
        {
          key: 'copyScript',
          label: '复制脚本',
          disabled: !query.data?.scriptContent,
          onClick: () => copy(query.data?.scriptContent, '脚本已复制'),
        },
        {
          key: 'copyOutput',
          label: query.data?.truncated ? '复制已截断输出' : '复制输出',
          disabled: !query.data?.output,
          onClick: () => copy(query.data?.output, '输出已复制'),
        },
        { builtin: 'exit' },
      ]}
      onExit={() => useWorkbenchStore.getState().removeContentTab(props.appNumber, props.tabKey)}
    />
  );
}
