export const userQueryKeys = {
  all: ['sys', 'user'] as const,
  currentOrganizations: (userId: string) =>
    [...userQueryKeys.all, 'currentOrganizations', userId] as const,
  lists: () => [...userQueryKeys.all, 'list'] as const,
  list: (params: object) => [...userQueryKeys.lists(), params] as const,
  details: () => [...userQueryKeys.all, 'detail'] as const,
  detail: (id: string | undefined) => [...userQueryKeys.details(), id] as const,
  roleAssignmentWorkspaces: () => [...userQueryKeys.all, 'roleAssignmentWorkspace'] as const,
  roleAssignmentWorkspace: (userId: string | undefined) =>
    [...userQueryKeys.roleAssignmentWorkspaces(), userId] as const,
};
