import { useQuery } from '@tanstack/react-query';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import { appWorkspaceApi } from '../appWorkspace/api';
import { appWorkspaceAccess } from '../appWorkspace/permissions';

export const formulaKeys = {
  catalog: ['sys', 'development', 'formula', 'catalog'] as const,
  versions: ['sys', 'development', 'formula', 'versions'] as const,
};

export function useFunctions(enabled = true) {
  const administrator = useUserStore(selectIsAdministrator);
  const access = usePermissionAccess(
    administrator && enabled ? appWorkspaceAccess.prefix : undefined,
  );
  const allowed =
    administrator && enabled && access.can(appWorkspaceAccess.permissions.formulaCatalog);
  return useQuery({
    queryKey: allowed ? formulaKeys.catalog : [...formulaKeys.catalog, 'inactive'],
    queryFn: ({ signal }) => appWorkspaceApi.formulaCatalog(signal),
    enabled: allowed,
    staleTime: 60_000,
  });
}
