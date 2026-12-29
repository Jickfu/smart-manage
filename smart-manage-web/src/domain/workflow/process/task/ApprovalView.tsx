import { useUserStore } from '@/stores/user';
import { useRef, useState } from 'react';
import { Button, Empty, Input, Spin } from 'antd';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { DomainView } from '@/domain/common/registry/DomainView';
import type { DomainViewProps } from '@/domain/common/registry/domainExtensions';
import { useBeforeCloseGuard } from '@/domain/common/page/tab/useBeforeCloseGuard';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import AppModal from '@/domain/common/component/AppModal';
import { generateUUID } from '@/utils';
import { invalidateRelatedBills } from '@/domain/sys/development/billConversion/runtime/queryKeys';
import { runtimeApi, runtimeKeys } from '../runtime/api';
import type { CompleteIntent, VersionedIntent } from '../runtime/types';
import RuntimeGraph from '../runtime/RuntimeGraph';
import ApprovalPanel from './ApprovalPanel';

type Intent =
  | { action: 'complete'; payload: CompleteIntent }
  | { action: 'withdraw'; payload: VersionedIntent };
type Draft = { taskId: string; version: number; opinion: string };

export default function ApprovalView({
  active,
  resourceId,
  context,
  onDirtyChange,
  onBack,
  onCompleted,
}: DomainViewProps) {
  const [chart, setChart] = useState(context?.initialMode === 'workflow');
  const [draft, setDraft] = useState<Draft>();
  const [processed, setProcessed] = useState<Intent>();
  const confirmationScope = useRef<symbol>(null);
  const lastIntent = useRef<{ identity: string; requestId: string } | undefined>(undefined);
  const client = useQueryClient();
  const confirm = useOperationConfirm();
  const feedback = useOperationFeedback();
  const fromBill = context?.businessAuthorized === 'true';
  // 个人消息中心允许无组织会话，工作流任务仍要求有效任职。
  const hasOrganization = useUserStore((state) => Boolean(state.userInfo?.currentOrgId));
  const query = useQuery({
    queryKey: runtimeKeys.personalDetail(resourceId!),
    queryFn: () => runtimeApi.personalDetail(resourceId!),
    enabled: hasOrganization && active && Boolean(resourceId),
    staleTime: 0,
    refetchOnMount: 'always',
    meta: { errorPresentation: 'local' },
  });
  // 改派或调岗后，旧任务和原单入口都不能沿用上次的参与资格。本人未提交的文字独立保留。
  const error = getBlockingQueryError({ error: query.error, data: undefined });
  const record =
    hasOrganization && query.isFetchedAfterMount && query.isSuccess && query.fetchStatus === 'idle'
      ? query.data
      : undefined;
  const mutation = useCommandMutation({
    mutationFn: (intent: Intent) =>
      intent.action === 'complete'
        ? runtimeApi.complete(intent.payload)
        : runtimeApi.withdraw(intent.payload),
    successMessage: (intent) =>
      intent.action === 'withdraw' ? '已撤回本轮申请' : '已提交办理意见',
    onSuccess: async (_result, intent) => {
      lastIntent.current = undefined;
      setProcessed(intent);
      setDraft(undefined);
      onDirtyChange?.(false);
      // 审批推进时自动节点可能生成目标单并反写源单，原单和关联记录须在返回时重读。
      invalidateRelatedBills(client);
      await client.invalidateQueries({ queryKey: runtimeKeys.all });
      onCompleted?.();
    },
    onSettled: async (_result, failure) => {
      // 并发改派、首票与撤回均可能改变可操作性。失败后重新读取资格，同时保留本地意见和重试请求号。
      if (failure) await client.invalidateQueries({ queryKey: runtimeKeys.all });
    },
  });
  useBeforeCloseGuard(context?.appNumber, context?.tabKey, Boolean(draft?.opinion));
  const back = async () => {
    if (mutation.isPending) return;
    if (
      draft?.opinion &&
      !(await confirm({
        type: 'warning',
        title: '意见尚未提交',
        description: '返回将丢失本次填写的内容。',
        confirmText: '返回',
        cancelText: '留在页面',
      }))
    )
      return;
    onDirtyChange?.(false);
    onBack?.();
  };
  const unavailableContent = draft?.opinion && (
    <>
      <span role="status">已保留未提交的内容供复制。</span>
      <Input.TextArea readOnly aria-label="未提交的内容" value={draft.opinion} rows={4} />
    </>
  );
  if (!record)
    return (
      <div className="sm-workflow-detail-state">
        <Button type="primary" onClick={() => void back()}>
          返回
        </Button>
        {!hasOrganization ? (
          <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无可用的任职组织" />
        ) : error && !query.isFetching ? (
          <RequestErrorState error={error} onRetry={() => void query.refetch()} />
        ) : (
          <Spin />
        )}
        {unavailableContent}
      </div>
    );

  // 同一人可能在不同步骤重复参与。旧任务或已办入口只能展示原意见，不能改办新的任务。
  // 任务提醒只定位发送时的席位。申请人的通知没有席位，不能自动领取当前的其他任务。
  const expectedTask = context?.taskId ?? context?.actionPayload;
  const withdrawn = processed?.action === 'withdraw';
  const task =
    record.status === 'RUNNING' &&
    !withdrawn &&
    context?.tab !== 'DONE' &&
    context?.tab !== 'STARTED' &&
    !fromBill &&
    record.myTaskId &&
    record.myTaskId !== processed?.payload.id
      ? record.tasks.find(
          (item) =>
            item.status === 'TODO' &&
            item.id === record.myTaskId &&
            (expectedTask === undefined || item.id === expectedTask),
        )
      : undefined;
  const stale = Boolean(draft && (draft.taskId !== task?.id || draft.version !== task?.version));
  const canWithdraw =
    record.canWithdraw &&
    !withdrawn &&
    context?.tab !== 'DONE' &&
    ((context?.tab !== 'TODO' && !context?.actionPayload) || !!task);
  const pending = mutation.isPending || !active || query.isFetching;
  const requestId = (identity: string) => {
    // 相同任务和同一组输入的重试必须使用同一个请求号。
    if (lastIntent.current?.identity !== identity)
      lastIntent.current = { identity, requestId: generateUUID() };
    return lastIntent.current.requestId;
  };
  const bindConfirmation = (createIntent: () => Intent) => {
    // 应用级确认框可跨越业务材料的卸载和重载，只允许发起确认时的审批栏提交。
    const scope = confirmationScope.current;
    return async () => {
      if (!scope || scope !== confirmationScope.current) {
        feedback.warning('审批材料已变化，请重新核对后操作。');
        return;
      }
      const intent = createIntent();
      try {
        await mutation.mutateAsync(intent);
      } catch {
        // 命令已反馈错误。结束本次确认，保留草稿和请求号，待材料重新通过核验后再确认。
        return;
      }
    };
  };
  const submit = (approved: boolean) => {
    if (!task || pending || stale) return;
    const manual = task.nodeType.toLowerCase() === 'manual';
    const opinion = draft?.opinion.trim() || '';
    if ((manual || !approved) && !opinion) {
      feedback.warning(manual ? '请填写办理内容' : '请填写驳回原因');
      return;
    }
    const input = { id: task.id, version: task.version, approved, opinion };
    const command = manual ? '完成' : approved ? '同意' : '驳回';
    void confirm({
      type: approved ? 'normal' : 'warning',
      title: command + '本次任务',
      description: `${record.number} · 第 ${record.round} 轮 · ${task.nodeName}\n${opinion || '未填写审批意见'}`,
      confirmText: command,
      onConfirm: bindConfirmation(() => ({
        action: 'complete',
        payload: { ...input, requestId: requestId(JSON.stringify(input)) },
      })),
    });
  };
  const withdraw = () => {
    if (!canWithdraw || pending) return;
    const input = { id: record.id, version: record.version };
    void confirm({
      type: 'warning',
      title: '撤回本轮申请',
      description: `${record.number} · 第 ${record.round} 轮。撤回后将关闭本轮所有待办，重新提交会发起新一轮审批。${draft?.opinion ? '未提交的内容将丢失。' : ''}`,
      confirmText: '撤回',
      onConfirm: bindConfirmation(() => ({
        action: 'withdraw',
        payload: { ...input, requestId: requestId(JSON.stringify(input)) },
      })),
    });
  };
  return (
    // 参与资格的快速复查可能合并掉加载帧。即使返回内容未变，也须让业务页重新读取本轮材料。
    <DomainView
      key={query.dataUpdatedAt}
      viewKey={record.approvalViewKey?.startsWith('approval:') ? record.approvalViewKey : ''}
      resourceId={record.id}
      context={{ ...context, businessType: record.businessType, businessId: record.businessId }}
      active={active}
      unavailableContent={unavailableContent}
      onBack={() => void back()}
      headerActions={[
        { key: 'back', label: '返回', disabled: pending, onClick: () => void back() },
        { key: 'chart', label: '流程图', disabled: pending, onClick: () => setChart(true) },
        {
          key: 'refresh',
          label: '刷新',
          loading: query.isFetching,
          disabled: pending,
          onClick: () => void query.refetch(),
        },
        ...(canWithdraw
          ? [
              {
                key: 'withdraw',
                label: '撤回',
                danger: true,
                disabled: pending,
                onClick: withdraw,
              },
            ]
          : []),
      ]}
      sidePanel={
        // 原单快照被拒绝时，宿主会撤下侧栏，流程图弹框也必须随之关闭。
        <>
          <ApprovalPanel
            confirmationScope={pending ? null : confirmationScope}
            record={record}
            task={task}
            stale={stale}
            pending={pending}
            opinion={draft?.opinion || ''}
            onDecision={submit}
            onOpinion={(opinion) => {
              if (!task || stale) return;
              setDraft(opinion ? { taskId: task.id, version: task.version, opinion } : undefined);
              onDirtyChange?.(Boolean(opinion));
            }}
          />
          <AppModal
            open={chart && active}
            title={`本轮流程图 · ${record.definitionName}`}
            width="90vw"
            bodyMode="fixed"
            onCancel={() => setChart(false)}
            footer={<Button onClick={() => setChart(false)}>关闭</Button>}
          >
            {chart && active && <RuntimeGraph detail={record} />}
          </AppModal>
        </>
      }
    />
  );
}
