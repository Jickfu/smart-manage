import { featureQueryKeys } from '@/domain/sys/base/feature/queryKeys';

export const designKeys = {
  all: ['workflow', 'process', 'design'] as const,
  lists: () => [...designKeys.all, 'list'] as const,
  list: (params: object = {}) => [...designKeys.lists(), params] as const,
  details: () => [...designKeys.all, 'detail'] as const,
  detail: (id?: string) => [...designKeys.details(), id] as const,
  // 目录变更随功能管理刷新，平台无需反向依赖可选工作流领域。
  businesses: [...featureQueryKeys.all, 'workflow', 'businesses'] as const,
  versions: (id: string) => [...designKeys.all, 'versions', id] as const,
};
