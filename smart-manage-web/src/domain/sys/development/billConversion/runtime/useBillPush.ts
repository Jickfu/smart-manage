import { useLayoutEffect, useRef, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { ApiError } from '@/api/ApiError';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import { getBillQueries } from '@/domain/common/registry/domainExtensions';
import { billQueryKeys } from '../../billRuntime/queryKeys';
import { billPushApi } from './api';
import { billPushKeys } from './queryKeys';
import { clearPushReceipt, pushReceiptKey, readPushReceipt, storePushReceipt } from './pushReceipt';
import type { BillIdentity, PushCommand } from './types';
import { useOpenBill } from './useOpenBill';

function queries(bill: BillIdentity) {
  const { objectKey, id } = bill;
  return [
    ...(getBillQueries(objectKey, id) ?? [
      billQueryKeys.lists(objectKey),
      billQueryKeys.record(objectKey, id),
    ]),
    billPushKeys.relations(bill),
  ];
}

export function useBillPush(bill: BillIdentity, userId: string, onClose: () => void) {
  const client = useQueryClient();
  const feedback = useOperationFeedback();
  const confirm = useOperationConfirm();
  const openBill = useOpenBill();
  const key = pushReceiptKey(userId, bill);
  const [pending, setPending] = useState(() => readPushReceipt(key, bill));
  // 确认框由应用层持有。原页关闭、切换组织或身份后，未确认的请求和后续导航都不得带入新页面。
  const session = useRef<string | null>(null);
  useLayoutEffect(() => {
    session.current = key;
    return () => {
      session.current = null;
    };
  }, [key]);

  const mutation = useCommandMutation({
    retry: false,
    gcTime: 0,
    networkMode: 'always',
    mutationFn: async (command: PushCommand) => {
      const original = readPushReceipt(key, bill);
      // 分次请求只在当前弹窗保留完整参数，会话中仅保留核对所需的标识。
      const receipt = storePushReceipt(key, command);
      try {
        return await billPushApi.execute(command);
      } catch (error) {
        // 仅首次请求收到明确的业务拒绝时才能结束核对。HTTP 200 包裹的系统异常同样不能证明未提交。
        if (
          !original &&
          error instanceof ApiError &&
          error.source === 'API' &&
          (error.httpStatus ?? 200) < 500 &&
          error.apiCode !== undefined &&
          ((error.apiCode >= 100400 && error.apiCode < 100500) || error.apiCode === 200001)
        ) {
          clearPushReceipt(key, bill, command);
        } else {
          setPending(receipt);
        }
        throw error;
      }
    },
    onSuccess: async (result, command) => {
      if (session.current !== key) return;
      clearPushReceipt(key, bill, command);
      feedback.success(
        (result.replayed ? '已确认原下推结果：' : '下推成功：') + result.name + ' ' + result.number,
      );
      onClose();
      const target = {
        objectKey: result.objectKey,
        id: result.id,
        expectedOrgId: bill.expectedOrgId,
      };
      // 成功后导航或刷新失败也不能再发一次业务命令。
      await Promise.all([
        openBill(result),
        refreshEditQueries(client, [...queries(bill), ...queries(target)]),
      ]);
    },
  });

  const execute = (command: PushCommand, description: string) =>
    confirm({
      type: 'normal',
      title: pending ? '按原请求重试' : '确认下推',
      description,
      confirmText: pending ? '重试' : '确认下推',
      onConfirm: () => {
        if (session.current !== key) {
          feedback.warning('操作页面已变化，请重新发起下推');
          return;
        }
        // 源端和目标端共用请求记录，不能覆盖在确认期间由另一入口留下的待核对请求。
        const existing = readPushReceipt(key, bill);
        if (existing && existing.requestId !== command.requestId) {
          setPending(existing);
          feedback.warning('此源单已有其他下推请求，请先核对原请求');
          return;
        }
        return mutation.mutateAsync(command);
      },
    });
  const discard = () =>
    pending &&
    confirm({
      type: 'warning',
      title: '结束核对',
      description: '此操作不会撤销原下推。请先在上下游中核对目标单据，重新下推可能生成重复的单据。',
      confirmText: '已核对，结束核对',
      onConfirm: () => {
        if (session.current !== key) return;
        clearPushReceipt(key, bill, pending);
        setPending(undefined);
      },
    });
  return { pending, execute, discard, running: mutation.isPending };
}
