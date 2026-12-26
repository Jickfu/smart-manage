export const managementKeys = {
  all: ['workflow', 'process', 'management'] as const,
  lists: () => [...managementKeys.all, 'list'] as const,
  list: (params: object = {}) => [...managementKeys.lists(), params] as const,
  details: () => [...managementKeys.all, 'detail'] as const,
  detail: (id?: string) => [...managementKeys.details(), id] as const,
  history: (params: object) => [...managementKeys.all, 'history', params] as const,
};
