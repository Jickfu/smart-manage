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
  // 前缀刷新默认吞掉错误，开启 throwOnError 后又会在首个失败处提前结束。
  // 先保留整组缓存失效语义，再逐条等待活跃查询，避免详情尚未回显就恢复编辑。
  const refreshes = keys.flatMap((queryKey) => [
    client.invalidateQueries({ queryKey, refetchType: 'none' }),
    ...client
      .getQueryCache()
      .findAll({ queryKey, type: 'active' })
      .map((query) =>
        client.refetchQueries({ queryKey: query.queryKey, exact: true }, { throwOnError: true }),
      ),
  ]);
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
