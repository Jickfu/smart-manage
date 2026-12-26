import { useQueryClient } from '@tanstack/react-query';
import { useIndividualDeleteMutation } from '@/domain/common/page/command/useIndividualDeleteMutation';
import { roleQueryKeys } from '@/domain/sys/base/role/queryKeys';
import { permissionApi } from './api';
import { permissionQueryKeys } from './queryKeys';

/** 权限删除命令及其缓存一致性规则。 */
export function usePermissionDeleteMutation(retainFailed: (ids: string[]) => void) {
  const queryClient = useQueryClient();
  return useIndividualDeleteMutation(
    permissionApi.delete,
    retainFailed,
    permissionQueryKeys.detail,
    () =>
      Promise.all([
        queryClient.invalidateQueries(
          { queryKey: roleQueryKeys.permissionWorkspaces() },
          { throwOnError: true },
        ),
        queryClient.invalidateQueries(
          { queryKey: permissionQueryKeys.lists() },
          { throwOnError: true },
        ),
        queryClient.invalidateQueries(
          { queryKey: ['authorization-query'] },
          { throwOnError: true },
        ),
      ]),
  );
}
