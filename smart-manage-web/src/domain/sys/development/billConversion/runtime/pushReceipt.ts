import type { BillIdentity, PushCommand } from './types';

// 按当前登录人、组织和来源单据隔离，不保留单据正文或可见名称。
export function pushReceiptKey(userId: string, bill: BillIdentity) {
  return ['sm', 'bill-push', userId, bill.expectedOrgId, bill.objectKey, bill.id].join(':');
}

export function readPushReceipt(key: string, bill: BillIdentity): PushCommand | undefined {
  try {
    const stored = JSON.parse(sessionStorage.getItem(key) ?? 'null') as PushCommand | null;
    if (!stored) return;
    const { requestId, ruleId, version, publishedVersion, businessDate } = stored;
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
    return { ...bill, requestId, ruleId, version, publishedVersion, businessDate };
  } catch {
    return;
  }
}

export function storePushReceipt(key: string, command: PushCommand) {
  try {
    sessionStorage.setItem(key, JSON.stringify(command));
  } catch {
    // 存储不可用时，当前弹框仍能按原请求重试。
  }
}

export function clearPushReceipt(key: string, command: PushCommand) {
  try {
    if (readPushReceipt(key, command)?.requestId === command.requestId)
      sessionStorage.removeItem(key);
  } catch {
    // 不因本地清理失败而把已经完成的下推报告为失败。
  }
}
