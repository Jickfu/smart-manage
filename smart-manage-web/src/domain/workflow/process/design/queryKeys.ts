export const designKeys = {
  all: ['workflow', 'process', 'design'] as const,
  lists: () => [...designKeys.all, 'list'] as const,
  list: (params: object = {}) => [...designKeys.lists(), params] as const,
  details: () => [...designKeys.all, 'detail'] as const,
  detail: (id?: string) => [...designKeys.details(), id] as const,
  businesses: ['workflow', 'businesses'] as const,
  versions: (id: string) => [...designKeys.all, 'versions', id] as const,
};
