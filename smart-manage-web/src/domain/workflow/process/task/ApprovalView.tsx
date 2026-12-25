import { useRef, useState } from 'react';
import { Button, Input, Spin } from 'antd';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { DomainView } from '@/domain/common/registry/DomainView';
import type { DomainViewProps } from '@/domain/common/registry/domainExtensions';
import { useBeforeCloseGuard } from '@/domain/common/page/tab/useBeforeCloseGuard';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import AppModal from '@/domain/common/component/AppModal';
import { generateUUID } from '@/utils';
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
  const lastIntent = useRef<{ identity: string; requestId: string } | undefined>(undefined);
  const client = useQueryClient();
  const confirm = useOperationConfirm();
  const feedback = useOperationFeedback();
  const query = useQuery({
    queryKey: runtimeKeys.personalDetail(resourceId!),
    queryFn: () => runtimeApi.personalDetail(resourceId!),
    enabled: active && Boolean(resourceId),
    meta: { errorPresentation: 'local-initial' },
  });
  const error = getBlockingQueryError(query);
  const record = error ? undefined : query.data;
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
        {error ? (
          <RequestErrorState error={error} onRetry={() => void query.refetch()} />
        ) : (
          <Spin spinning={isInitialQueryPending(query)} />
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
    !context?.businessAuthorized &&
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
      onConfirm: () =>
        mutation.mutateAsync({
          action: 'complete',
          payload: { ...input, requestId: requestId(JSON.stringify(input)) },
        }),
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
      onConfirm: () =>
        mutation.mutateAsync({
          action: 'withdraw',
          payload: { ...input, requestId: requestId(JSON.stringify(input)) },
        }),
    });
  };
  return (
    <>
      <DomainView
        viewKey={`approval:${record.businessType}`}
        resourceId={record.id}
        context={{ ...context, businessId: record.businessId }}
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
          <ApprovalPanel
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
        }
      />
      <AppModal
        open={chart}
        title={`本轮流程图 · ${record.definitionName}`}
        width="90vw"
        bodyMode="fixed"
        onCancel={() => setChart(false)}
        footer={<Button onClick={() => setChart(false)}>关闭</Button>}
      >
        {chart && active && <RuntimeGraph detail={record} />}
      </AppModal>
    </>
  );
}
