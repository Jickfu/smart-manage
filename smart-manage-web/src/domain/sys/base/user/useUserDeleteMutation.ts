import { useQueryClient } from '@tanstack/react-query';
import { useIndividualDeleteMutation } from '@/domain/common/page/command/useIndividualDeleteMutation';
import { roleQueryKeys } from '@/domain/sys/base/role/queryKeys';
import { userApi } from './api';
import { userQueryKeys } from './queryKeys';

/** 用户删除命令及其缓存一致性规则。 */
export function useUserDeleteMutation(retainFailed: (ids: string[]) => void) {
  const queryClient = useQueryClient();
  return useIndividualDeleteMutation(
    userApi.delete,
    retainFailed,
    userQueryKeys.detail,
    (affectedIds) =>
      Promise.all([
        queryClient.invalidateQueries({ queryKey: userQueryKeys.lists() }, { throwOnError: true }),
        queryClient.invalidateQueries({ queryKey: roleQueryKeys.lists() }, { throwOnError: true }),
        ...affectedIds.map((id) =>
          queryClient.invalidateQueries({
            queryKey: userQueryKeys.roleAssignmentWorkspace(id),
            exact: true,
          }),
        ),
      ]),
  );
}
