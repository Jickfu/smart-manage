import type { CacheScopeFilter } from './types';

export const cacheQueryKeys = {
  overview: () => ['sys-monitor-cache', 'overview'] as const,
  runtime: () => ['sys-monitor-cache', 'runtime'] as const,
  scopeTree: () => ['sys-monitor-cache', 'scope-tree'] as const,
  entryLists: () => ['sys-monitor-cache', 'entries'] as const,
  entries: (scope: CacheScopeFilter) => [...cacheQueryKeys.entryLists(), scope] as const,
  values: () => ['sys-monitor-cache', 'value'] as const,
  value: (id?: string) => [...cacheQueryKeys.values(), id] as const,
};
