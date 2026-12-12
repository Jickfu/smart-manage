import type { PageNoticeConfig } from '@/domain/common/component/PageNotice';

/** 只限制对应命令，保留跨页选择，不把服务端的一次批量操作拆成多次提交。 */
export function getBatchLimitNotice(
  count: number,
  limit: number,
  operation: string,
): PageNoticeConfig | undefined {
  if (count <= limit) return undefined;
  return {
    key: 'batch-limit',
    type: 'warning',
    title: `${operation}单次最多选择 ${limit} 项，当前已选 ${count} 项`,
  };
}
