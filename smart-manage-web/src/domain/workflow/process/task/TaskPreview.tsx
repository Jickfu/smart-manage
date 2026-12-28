import { useUserStore } from '@/stores/user';
import { useQuery } from '@tanstack/react-query';
import { Empty, Spin } from 'antd';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import type { DomainViewProps } from '@/domain/common/registry/domainExtensions';
import { runtimeApi, runtimeKeys } from '../runtime/api';
import { documentNumberLabel } from '../runtime/presentation';
import InboxPreviewItem from '@/domain/common/component/InboxPreviewItem';

export default function TaskPreview({ active }: DomainViewProps) {
  // 个人消息中心允许无组织会话，工作流任务仍要求有效任职。
  const hasOrganization = useUserStore((state) => Boolean(state.userInfo?.currentOrgId));
  const query = useQuery({
    queryKey: [...runtimeKeys.mine('TODO'), 'preview'],
    queryFn: () => runtimeApi.mine('TODO', { pageNum: 1, pageSize: 10 }),
    enabled: hasOrganization && active,
    meta: { errorPresentation: 'local-initial' },
  });
  if (!hasOrganization)
    return <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无可用的任职组织" />;
  const error = getBlockingQueryError(query);
  if (error) return <RequestErrorState error={error} onRetry={() => void query.refetch()} />;
  return (
    <Spin spinning={isInitialQueryPending(query)}>
      {query.data?.records.length === 0 && (
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无待处理任务" />
      )}
      {query.data?.records.map((task) => (
        <InboxPreviewItem
          key={task.id}
          title={`${task.applicantName} · ${task.nodeName}`}
          summary={documentNumberLabel(task.number, task.currentNumber)}
          time={task.createTime}
        />
      ))}
    </Spin>
  );
}
