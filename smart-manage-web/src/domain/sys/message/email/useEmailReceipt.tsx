import { useRef, useState } from 'react';
import { sm3 } from 'sm-crypto';
import { Button, Space } from 'antd';
import { useQueryClient } from '@tanstack/react-query';
import { ApiError } from '@/api/ApiError';
import { useUserStore } from '@/stores/user';
import { generateUUID } from '@/utils';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import type { PageNoticeConfig } from '@/domain/common/component/PageNotice';
import { useMessageNavigation } from '../home/useMessageNavigation';
import { emailRecordQueryKeys } from './queryKeys';
import { emailApi } from './api';

interface PendingReceipt {
  requestId: string;
  sourceTaskId?: string;
  composeDigest?: string;
}

// 会话存储仅保留请求标识、发信参数摘要或重发来源，不持久化正文、用户或邮箱。
function pendingReceipt(key: string, retry: boolean): PendingReceipt | undefined {
  try {
    const pending = JSON.parse(sessionStorage.getItem(key) ?? 'null') as PendingReceipt | null;
    if (!pending || !/^[\da-f]{8}-(?:[\da-f]{4}-){3}[\da-f]{12}$/i.test(pending.requestId)) return;
    if (retry ? !/^\d+$/.test(pending.sourceTaskId ?? '') : pending.sourceTaskId !== undefined)
      return;
    return {
      requestId: pending.requestId,
      sourceTaskId: pending.sourceTaskId,
      composeDigest: pending.composeDigest,
    };
  } catch {
    return undefined;
  }
}

export function useEmailReceipt(mode: 'compose' | 'retry') {
  const feedback = useOperationFeedback();
  const confirm = useOperationConfirm();
  const client = useQueryClient();
  const openList = useMessageNavigation()('email_record');
  const userId = useUserStore((state) => state.userInfo?.id);
  const key = 'sm:message:' + userId + ':' + mode;
  const [pending, setPending] = useState(() => pendingReceipt(key, mode === 'retry'));
  const [taskId, setTaskId] = useState<string>();
  const active = useRef(false);
  const payload = useRef<Record<string, unknown> | null>(null);
  const complete = (receipt: PendingReceipt) => {
    // 重定位会重建列表，上一实例迟到的回执只能清除自己的请求。
    setPending((current) => (current?.requestId === receipt.requestId ? undefined : current));
    if (pendingReceipt(key, mode === 'retry')?.requestId !== receipt.requestId) return;
    try {
      sessionStorage.removeItem(key);
    } catch {
      /* 存储受限时只更新内存。 */
    }
  };
  const update = (receipt: PendingReceipt) => {
    setPending(receipt);
    try {
      sessionStorage.setItem(key, JSON.stringify(receipt));
    } catch {
      // 站点存储受限时仍在当前页保留回执。
    }
  };
  const command = useCommandMutation({
    retry: false,
    networkMode: 'always',
    mutationFn: async ({
      receipt,
      checkOnly,
      replay,
    }: {
      receipt: PendingReceipt;
      checkOnly: boolean;
      replay: boolean;
    }) => {
      const { sourceTaskId, requestId } = receipt;
      const content = payload.current;
      payload.current = null;
      if (checkOnly) return emailApi.receipt(requestId, sourceTaskId);
      try {
        if (sourceTaskId) return await emailApi.retry(sourceTaskId, requestId);
        return await emailApi.send({ ...content, requestId });
      } catch (error) {
        // 明确拒绝的首次请求没有产生任务。核对期间收到参数冲突时仍保留原请求。
        if (
          !replay &&
          error instanceof ApiError &&
          error.source === 'API' &&
          (error.httpStatus ?? 200) < 500 &&
          error.apiCode !== undefined &&
          [100400, 100401, 100403, 100404, 100409, 100419, 100422, 100429, 100502].includes(
            error.apiCode,
          )
        ) {
          complete(receipt);
          throw error;
        }
        throw new Error('提交结果待核实，请先查询原请求，勿另行发送。');
      }
    },
    onSuccess: async (id, { receipt }) => {
      if (!id) {
        feedback.warning('暂未查到任务，原请求可能仍在处理。请稍后再核对或使用同一请求重试。');
        return;
      }
      complete(receipt);
      setTaskId(String(id));
      feedback.success('已创建邮件任务 ' + id);
      await client.invalidateQueries(
        { queryKey: emailRecordQueryKeys.lists() },
        { throwOnError: true },
      );
    },
  });
  const run = async (
    checkOnly: boolean,
    sourceTaskId?: string,
    values?: Record<string, unknown>,
  ) => {
    if (active.current || (pending && pending.sourceTaskId !== sourceTaskId)) return false;
    const requestId = pending?.requestId ?? generateUUID();
    // 只有服务端已收到原请求时才能靠回执识别参数变更。首次请求未送达也不能把新邮件当成原请求发送。
    const composeDigest =
      mode === 'compose' && !checkOnly ? sm3(JSON.stringify([requestId, values])) : undefined;
    if (composeDigest && pending && pending.composeDigest !== composeDigest) {
      feedback.warning('无法确认邮件与原请求一致，请核对原请求。需要发送新内容时，请先结束核对。');
      return false;
    }
    active.current = true;
    const receipt = pending ?? { requestId, sourceTaskId, composeDigest };
    payload.current = values ?? null;
    if (!checkOnly) {
      setTaskId(undefined);
      update(receipt);
    }
    try {
      return !!(await command.mutateAsync({ receipt, checkOnly, replay: !!pending }));
    } catch {
      // 领域命令已显示反馈，未确认成功时保留原表单。
      return false;
    } finally {
      payload.current = null;
      active.current = false;
    }
  };
  const discard = async () => {
    if (
      await confirm({
        type: 'normal',
        title: '结束本次核对？',
        description:
          '原请求可能已创建任务，结束核对不会取消它。请先检查发送记录，重新提交可能造成重复投递。',
        confirmText: '结束核对',
      })
    ) {
      if (!active.current && pending) complete(pending);
    }
  };
  const notice: PageNoticeConfig | undefined =
    pending && !command.isPending
      ? {
          key: pending.requestId,
          type: 'warning',
          title: (
            <Space wrap>
              {pending.sourceTaskId
                ? '原任务 ' + pending.sourceTaskId + ' 的重发结果待核实'
                : '邮件提交结果待核实'}
              <Button size="small" onClick={() => void run(true, pending.sourceTaskId)}>
                核对原请求
              </Button>
              {pending.sourceTaskId && (
                <Button size="small" onClick={() => void run(false, pending.sourceTaskId)}>
                  按原请求重试
                </Button>
              )}
              <Button size="small" onClick={() => void discard()}>
                结束核对
              </Button>
            </Space>
          ),
          description: '请求标识 ' + pending.requestId + '。确认前请勿另行发送。',
        }
      : taskId
        ? {
            key: taskId,
            type: 'success',
            closable: true,
            title: (
              <Space wrap>
                邮件任务 {taskId} 已创建
                {openList && (
                  <Button size="small" onClick={() => openList({ id: taskId })}>
                    查看发送记录
                  </Button>
                )}
              </Space>
            ),
          }
        : undefined;
  return {
    notice,
    pending,
    taskId,
    isPending: command.isPending,
    submit: (sourceTaskId?: string, values?: Record<string, unknown>) =>
      run(false, sourceTaskId, values),
  };
}
