import { Button, Select, Spin } from 'antd';
import { useQuery } from '@tanstack/react-query';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import type { DomainViewProps } from '@/domain/common/registry/domainExtensions';
import { phaseLabels } from '../runtime/presentation';
import ApprovalView from './ApprovalView';
import './billHistory.css';

/** 原单入口由原单权限限定可选轮次，再由工作流核验参与资格。查看不会领取办理任务。 */
export default function BillHistoryView(props: DomainViewProps) {
  const { active, resourceId, context, onBack, loadHistory, onSelectHistory } = props;
  const businessId = context?.businessId;
  const businessType = context?.businessType;
  const rounds = useQuery({
    queryKey: ['workflow', 'bill-history', businessType, businessId],
    queryFn: () => loadHistory!(businessId!),
    enabled: active && !!businessType && !!businessId && !!loadHistory,
    staleTime: 0,
    meta: { errorPresentation: 'local' },
  });
  // 每次从原单进入都要重新确认查看权。失败也会改变 isFetchedAfterMount，不能把缓存当作本次授权。
  const error = getBlockingQueryError({ error: rounds.error, data: undefined });
  const failure = error && (
    <RequestErrorState error={error} onRetry={() => void rounds.refetch()} />
  );
  const rows =
    rounds.isFetchedAfterMount && rounds.isSuccess && rounds.fetchStatus === 'idle'
      ? rounds.data
      : undefined;
  if (context?.initialMode === 'rounds') {
    return (
      <AppModal
        title="选择审批轮次"
        open={active}
        onCancel={() => onBack?.()}
        footer={<Button onClick={onBack}>关闭</Button>}
      >
        {failure || (
          <Select
            className="sm-workflow-bill-rounds"
            placeholder="选择审批轮次"
            loading={rounds.isFetching}
            options={rows?.map((round, index, items) => ({
              value: round.instanceId,
              label: `第 ${items.length - index} 轮 · ${phaseLabels[round.state as keyof typeof phaseLabels] ?? round.state} · ${round.createTime}`,
            }))}
            onChange={(id: string) => onSelectHistory?.('opinions', id)}
          />
        )}
      </AppModal>
    );
  }
  if (!rows?.some((row) => row.instanceId === resourceId)) {
    return (
      <div className="sm-workflow-detail-state">
        <Button onClick={onBack}>返回</Button>
        {failure || (rows ? '此单据没有对应的审批轮次' : <Spin />)}
      </div>
    );
  }
  // 原单的列表或编辑快照可能早于最近一次重提。轮次按倒序返回，仅明选历史时固定旧实例。
  const instanceId = context?.historySelection === 'explicit' ? resourceId : rows[0]!.instanceId;
  return (
    <ApprovalView
      {...props}
      key={instanceId}
      resourceId={instanceId}
      context={{ ...context, businessAuthorized: 'true' }}
    />
  );
}
