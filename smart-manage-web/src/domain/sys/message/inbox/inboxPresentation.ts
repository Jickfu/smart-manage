import type { InboxLevel, InboxMessageStatus, InboxReceiptKey } from './types';

export const inboxStatusLabels: Record<InboxMessageStatus, string> = {
  DRAFT: '草稿',
  PENDING: '等待发布',
  PUBLISHING: '发布中',
  PUBLISHED: '已发布',
  FAILED: '发布失败',
};

export const inboxLevelLabels: Record<InboxLevel, string> = {
  NORMAL: '普通',
  IMPORTANT: '重要',
  URGENT: '紧急',
};

/** 时间只在展示层格式化，微秒收件键必须原样提交。 */
export const formatInboxTime = (value: string) => value.slice(0, 16).replace('T', ' ');
export const inboxReceiptId = (receipt: InboxReceiptKey) =>
  `${receipt.receivedTime}:${receipt.messageId}`;

/** 列表行和预览含消息文本，导航和已读命令只保留完整收件键。 */
export const inboxReceiptKey = ({ messageId, receivedTime }: InboxReceiptKey) => ({
  messageId,
  receivedTime,
});

/** 禁止定时器溢出或无效配置形成高频请求；0只停止定时轮询。 */
export function inboxPollingInterval(seconds?: number): number | false {
  return Number.isInteger(seconds) && seconds! >= 10 && seconds! <= 2147483
    ? seconds! * 1000
    : false;
}
