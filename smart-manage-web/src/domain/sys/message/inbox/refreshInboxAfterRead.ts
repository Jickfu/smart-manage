import type { InfiniteData, QueryClient } from '@tanstack/react-query';
import { inboxReceiptId } from './inboxPresentation';
import { inboxQueryKeys } from './queryKeys';
import type { InboxCursorPage, InboxReceiptKey } from './types';

export const UNREAD_LIST_FRESH_MS = 30_000;

/** 已读只会从未读集合中删除记录，后续游标仍以原始时间和消息 ID 为边界。 */
export async function refreshInboxAfterRead(client: QueryClient, receipts?: InboxReceiptKey[]) {
  // 详情打开前可能已经发出翻页请求。隐藏列表不会自动重查，不能让迟到的旧页覆盖本次已读结果。
  await client.cancelQueries({ queryKey: inboxQueryKeys.lists(), type: 'inactive' });
  if (!receipts) return client.invalidateQueries({ queryKey: inboxQueryKeys.all });
  const removed = new Set(receipts.map(inboxReceiptId));
  const updated = new Set<string>();
  const candidates = client.getQueryCache().findAll({ queryKey: inboxQueryKeys.unreadLists() });
  for (const query of candidates) {
    const state = query.state;
    // 刷新中、过期、拒绝访问等情况都交由原查询重取，避免旧数据覆盖新结果或清除阻断状态。
    if (
      state.status !== 'success' ||
      state.fetchStatus !== 'idle' ||
      state.isInvalidated ||
      Date.now() - state.dataUpdatedAt >= UNREAD_LIST_FRESH_MS
    )
      continue;
    const data = state.data as InfiniteData<InboxCursorPage>;
    const pages = data.pages.map((page) => {
      const records = page.records.filter((item) => !removed.has(inboxReceiptId(item)));
      return records.length === page.records.length ? page : { ...page, records };
    });
    if (
      pages.every((page, index) => page === data.pages[index]) ||
      (pages.every((page) => !page.records.length) && pages.at(-1)?.hasMore)
    )
      continue;
    client.setQueryData(query.queryKey, { ...data, pages }, { updatedAt: state.dataUpdatedAt });
    updated.add(query.queryHash);
  }
  // 预览、角标、详情和其余列表按原协议刷新，局部移除不延长服务端快照的有效期。
  return client.invalidateQueries({
    queryKey: inboxQueryKeys.all,
    predicate: (query) => !updated.has(query.queryHash),
  });
}
