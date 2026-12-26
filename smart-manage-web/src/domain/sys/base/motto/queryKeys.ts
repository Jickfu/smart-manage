import type { QueryClient } from '@tanstack/react-query';

export const mottoQueryKeys = {
  all: ['sys', 'motto'] as const,
  current: (open: boolean) => [...mottoQueryKeys.all, 'current', open] as const,
  lists: () => [...mottoQueryKeys.all, 'list'] as const,
  periodCounts: () => [...mottoQueryKeys.lists(), 'period-counts'] as const,
  detail: (id?: string) => [...mottoQueryKeys.all, 'detail', id] as const,
};

/** 在首笔统计尚未返回时也要重新读取，避免复用保存前发起的查询。 */
export async function refreshMottoLists(client: QueryClient) {
  await client.cancelQueries({ queryKey: mottoQueryKeys.periodCounts() });
  await client.invalidateQueries({ queryKey: mottoQueryKeys.lists() });
}
