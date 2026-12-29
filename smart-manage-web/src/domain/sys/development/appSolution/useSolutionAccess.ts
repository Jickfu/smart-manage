import { createAccessDeniedError } from '@/domain/common/page/access/access';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import { appSolutionAccess } from './permissions';

export function useSolutionAccess(...required: string[]) {
  const administrator = useUserStore(selectIsAdministrator);
  const access = usePermissionAccess(administrator ? appSolutionAccess.prefix : undefined);
  const allowed = administrator && required.every(access.can);
  return {
    can: access.can,
    loading: access.loading,
    retry: administrator ? () => void access.refetch() : undefined,
    allowed,
    error:
      access.error ??
      (!access.loading && !allowed ? createAccessDeniedError('无权访问应用方案') : null),
  };
}
