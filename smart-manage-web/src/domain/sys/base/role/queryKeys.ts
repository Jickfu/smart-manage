export const roleQueryKeys = {
  all: ['sys', 'role'] as const,
  defaultRole: () => [...roleQueryKeys.all, 'defaultRole'] as const,
  permissionWorkspaces: () => [...roleQueryKeys.all, 'permissionWorkspace'] as const,
  permissionWorkspace: (id: string | undefined) =>
    [...roleQueryKeys.permissionWorkspaces(), id] as const,
  dataScopeWorkspace: (id: string | undefined) =>
    [...roleQueryKeys.detail(id), 'data-scopes'] as const,
  lists: () => [...roleQueryKeys.all, 'list'] as const,
  list: (params: object) => [...roleQueryKeys.lists(), params] as const,
  details: () => [...roleQueryKeys.all, 'detail'] as const,
  detail: (id: string | undefined) => [...roleQueryKeys.details(), id] as const,
};
