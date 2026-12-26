import { useQueryClient } from '@tanstack/react-query';
import { ApiError } from '@/api/ApiError';
import { isErrorFeedbackSuppressed } from '@/api/errorPresentation';
import { isResourceUnavailable } from '@/api/queryErrorFeedback';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { cacheApi } from './api';
import { cacheQueryKeys } from './queryKeys';
import type { CacheEntry } from './types';

type Removal =
  | { kind: 'delete'; entries: CacheEntry[] }
  | { kind: 'clear'; cacheName: string }
  | { kind: 'clearAll' };

/** 请求被明确拦截时保留现有页面，由认证链路或命令组件负责唯一一次提示。 */
function wasRejected(error: Error) {
  if (isErrorFeedbackSuppressed(error) || isResourceUnavailable(error)) return true;
  if (!(error instanceof ApiError)) return false;
  return (
    [400, 422, 429].includes(error.httpStatus ?? 0) ||
    [100400, 100422, 100429].includes(error.apiCode ?? 0)
  );
}

async function remove(command: Removal) {
  if (command.kind === 'delete') {
    const count = await cacheApi.delete(
      command.entries.map(({ storage, cacheName, key }) => ({ storage, cacheName, key })),
    );
    return `已删除 ${count} 个缓存条目`;
  }
  if (command.kind === 'clear') {
    await cacheApi.clear(command.cacheName);
    return '该类应用缓存已清理';
  }
  await cacheApi.clearAll();
  return '全部已登记应用缓存已清理';
}

export function useCacheRemoval(clearSelection: () => void) {
  const client = useQueryClient();
  const confirmOperation = useOperationConfirm();
  const feedback = useOperationFeedback();
  const mutation = useCommandMutation({
    mutationFn: remove,
    retry: false,
    onSuccess: (message) => feedback.success(message),
    onSettled: async (_, error, command) => {
      if (error && wasRejected(error)) return;
      clearSelection();
      // 删除可能影响其他分页和检索条件。仅重置命中的预览，保留其他类别和基础设施的快照。
      const removed =
        command.kind === 'delete'
          ? new Set(command.entries.map((entry) => entry.identity))
          : undefined;
      await Promise.all([
        client.resetQueries({ queryKey: cacheQueryKeys.entryLists() }),
        client.resetQueries({
          queryKey: cacheQueryKeys.values(),
          predicate: ({ queryKey }) => {
            const identity = queryKey[cacheQueryKeys.values().length];
            if (typeof identity !== 'string') return false;
            if (removed) return removed.has(identity);
            if (command.kind === 'clear') return identity.startsWith(`REDIS|${command.cacheName}|`);
            return identity.startsWith('REDIS|') && !identity.startsWith('REDIS||');
          },
        }),
        client.invalidateQueries({ queryKey: cacheQueryKeys.overview() }),
        client.invalidateQueries({ queryKey: cacheQueryKeys.runtime() }),
      ]);
      if (error) {
        feedback.warning('清理可能已部分生效，请核对刷新后的结果再决定是否重新操作。');
      }
    },
  });
  const confirm = (command: Removal, title: string, description: string) =>
    void confirmOperation({
      type: command.kind === 'delete' ? 'delete' : 'destructive',
      title,
      description,
      confirmText: command.kind === 'delete' ? '确认删除' : '确认清空',
      // 多批清理失败时结果可能已部分生效。统一反馈后关闭本次确认，禁止复用旧范围重试。
      onConfirm: () => mutation.mutateAsync(command).catch(() => undefined),
    });

  return {
    pending: mutation.isPending ? mutation.variables.kind : undefined,
    deleteEntries: (entries: CacheEntry[], label: string) =>
      confirm(
        { kind: 'delete', entries },
        `删除 ${entries.length} 个缓存条目？`,
        `仅删除“${label}”中选中的应用缓存条目，请确认数据可以安全重建。`,
      ),
    clearCategory: (cacheName: string, label: string) =>
      confirm(
        { kind: 'clear', cacheName },
        `清理“${label}”的全部条目？`,
        `仅清理共享 Redis 中“${label}”的全部条目，不受搜索条件、选中项和分页限制。`,
      ),
    clearAll: () =>
      confirm(
        { kind: 'clearAll' },
        '清空全部已登记应用缓存？',
        '将清理共享 Redis 中全部已登记的应用缓存，不受当前筛选范围限制。登录会话、验证码等基础设施缓存不受影响。',
      ),
  };
}
