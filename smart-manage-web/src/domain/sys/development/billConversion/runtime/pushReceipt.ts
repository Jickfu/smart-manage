import { ApiError } from '@/api/ApiError';
import type { BillIdentity, PushCommand } from './types';

type PushReceipt = Pick<
  PushCommand,
  'requestId' | 'ruleId' | 'version' | 'publishedVersion' | 'businessDate'
>;
interface PendingPush extends PushReceipt {
  command?: PushCommand;
}

// 按当前登录人、组织和来源单据隔离，不保留单据正文或可见名称。
export function pushReceiptKey(userId: string, bill: BillIdentity) {
  return ['sm', 'bill-push', userId, bill.expectedOrgId, bill.objectKey, bill.id].join(':');
}

export function readPushReceipt(key: string, bill: BillIdentity): PendingPush | undefined {
  try {
    const stored = JSON.parse(sessionStorage.getItem(key) ?? 'null') as
      | (PushReceipt & { partial: boolean })
      | null;
    if (!stored) return;
    const { requestId, ruleId, version, publishedVersion, businessDate, partial } = stored;
    if (
      typeof requestId !== 'string' ||
      !/^[\da-f]{8}-(?:[\da-f]{4}-){3}[\da-f]{12}$/i.test(requestId) ||
      typeof ruleId !== 'string' ||
      !ruleId ||
      !Number.isSafeInteger(version) ||
      !Number.isSafeInteger(publishedVersion) ||
      typeof businessDate !== 'string' ||
      !/^\d{4}-\d{2}-\d{2}$/.test(businessDate)
    )
      return;
    const receipt = { requestId, ruleId, version, publishedVersion, businessDate };
    // 只有明确标记为整单的请求才能恢复命令。分次选择及数量离开弹窗后不可重建。
    return partial === false ? { ...receipt, command: { ...bill, ...receipt } } : receipt;
  } catch {
    return;
  }
}

export function storePushReceipt(key: string, command: PushCommand): PendingPush {
  const { requestId, ruleId, version, publishedVersion, businessDate } = command;
  const receipt = { requestId, ruleId, version, publishedVersion, businessDate };
  try {
    sessionStorage.setItem(
      key,
      JSON.stringify({ ...receipt, partial: command.quantities !== undefined }),
    );
  } catch {
    // 存储不可用时，当前弹框仍能按原请求重试。
  }
  return { ...receipt, command };
}

export function clearPushReceipt(key: string, bill: BillIdentity, receipt: PushReceipt) {
  try {
    if (readPushReceipt(key, bill)?.requestId === receipt.requestId) sessionStorage.removeItem(key);
  } catch {
    // 不因本地清理失败而把已经完成的下推报告为失败。
  }
}

export function definitiveRejection(error: unknown) {
  return (
    error instanceof ApiError &&
    error.source === 'API' &&
    (error.httpStatus ?? 200) < 500 &&
    error.apiCode !== undefined &&
    ((error.apiCode >= 100400 && error.apiCode < 100500) || error.apiCode === 200001)
  );
}
