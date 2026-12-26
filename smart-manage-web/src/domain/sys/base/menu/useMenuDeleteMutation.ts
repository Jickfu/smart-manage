import { useQueryClient } from '@tanstack/react-query';
import { useIndividualDeleteMutation } from '@/domain/common/page/command/useIndividualDeleteMutation';
import { menuApi } from './api';
import { menuQueryKeys } from './queryKeys';
import { roleQueryKeys } from '../role/queryKeys';

/** 菜单删除命令及其列表、详情、树缓存一致性规则。 */
export function useMenuDeleteMutation(retainFailed: (ids: string[]) => void) {
  const queryClient = useQueryClient();
  return useIndividualDeleteMutation(menuApi.delete, retainFailed, menuQueryKeys.detail, () =>
    Promise.all([
      queryClient.invalidateQueries({ queryKey: roleQueryKeys.permissionWorkspaces() }),
      queryClient.invalidateQueries({ queryKey: ['authorization-query', 'usage'] }),
      queryClient.invalidateQueries({ queryKey: menuQueryKeys.trees() }, { throwOnError: true }),
      queryClient.invalidateQueries({ queryKey: menuQueryKeys.lists() }, { throwOnError: true }),
      queryClient.invalidateQueries({ queryKey: menuQueryKeys.catalog() }, { throwOnError: true }),
      queryClient.invalidateQueries(
        { queryKey: menuQueryKeys.userMenus() },
        { throwOnError: true },
      ),
    ]),
  );
}
