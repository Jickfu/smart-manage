export const permissionQueryKeys = {
  all: ['sys', 'permission'] as const,
  catalog: () => [...permissionQueryKeys.all, 'catalog'] as const,
  lists: () => [...permissionQueryKeys.all, 'list'] as const,
  list: (params: object) => [...permissionQueryKeys.lists(), params] as const,
  details: () => [...permissionQueryKeys.all, 'detail'] as const,
  detail: (id: string | null) => [...permissionQueryKeys.details(), id] as const,
};
