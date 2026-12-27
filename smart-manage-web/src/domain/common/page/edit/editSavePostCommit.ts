import type { QueryClient, QueryKey } from '@tanstack/react-query';

export type EditSavePostCommitResult =
  | 'success'
  | 'tab-sync-failed'
  | 'cache-refresh-failed'
  | 'tab-sync-and-cache-refresh-failed';

interface EditSavePostCommitActions {
  syncTab: () => void | Promise<unknown>;
  refreshCache: () => Promise<unknown>;
}

export async function refreshEditQueries(client: QueryClient, keys: readonly QueryKey[]) {
  const cache = client.getQueryCache();
  const active = [
    ...new Set(keys.flatMap((queryKey) => cache.findAll({ queryKey, type: 'active' }))),
  ].filter((query) => !query.isStatic());
  // 重叠前缀只刷新一次，逐条等待所有结果。离线时 refetch 会立即返回，暂停不代表已回显。
  const refreshes = [
    ...keys.map((queryKey) => client.invalidateQueries({ queryKey, refetchType: 'none' })),
    ...active.map(async (query) => {
      const target = { queryKey: query.queryKey, exact: true, type: 'active' } as const;
      // 列表首查可能始于写入前，不能复用旧请求。晋升或主动清除旧详情后发起的首查必须保留。
      if (
        query.meta?.listPage === true &&
        query.state.data === undefined &&
        query.state.fetchStatus === 'fetching'
      ) {
        await client.cancelQueries(target);
      }
      await client.refetchQueries(target);
      if (query.state.error) throw query.state.error;
      if (query.state.fetchStatus === 'paused') throw new Error('页面数据刷新已暂停');
    }),
  ];
  const results = await Promise.allSettled(refreshes);
  const failure = results.find((result) => result.status === 'rejected');
  if (failure) throw failure.reason;
}

/** 远端保存已经成功；两个本地同步阶段独立执行，不能重新归类为保存失败。 */
export async function runEditSavePostCommit({
  syncTab,
  refreshCache,
}: EditSavePostCommitActions): Promise<EditSavePostCommitResult> {
  let tabSyncFailed = false;
  let cacheRefreshFailed = false;
  try {
    await syncTab();
  } catch {
    tabSyncFailed = true;
  }
  try {
    await refreshCache();
  } catch {
    cacheRefreshFailed = true;
  }
  if (tabSyncFailed && cacheRefreshFailed) return 'tab-sync-and-cache-refresh-failed';
  if (tabSyncFailed) return 'tab-sync-failed';
  if (cacheRefreshFailed) return 'cache-refresh-failed';
  return 'success';
}

export function getEditSavePostCommitFeedback(
  result: EditSavePostCommitResult,
  isAddNew: boolean,
): { type: 'success' | 'warning' | 'error'; message: string } {
  if (result === 'success') {
    return { type: 'success', message: isAddNew ? '新增成功' : '保存成功' };
  }
  const warnings = {
    'tab-sync-failed': '保存已成功，但工作台页签同步失败',
    'cache-refresh-failed': '保存已成功，但页面数据刷新失败',
    'tab-sync-and-cache-refresh-failed': '保存已成功，但页签同步和页面数据刷新均失败',
  };
  return {
    type: result === 'cache-refresh-failed' ? 'warning' : 'error',
    message: warnings[result],
  };
}
