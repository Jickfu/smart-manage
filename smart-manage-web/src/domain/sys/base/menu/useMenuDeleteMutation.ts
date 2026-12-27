import { useQueryClient } from '@tanstack/react-query';
import { useIndividualDeleteMutation } from '@/domain/common/page/command/useIndividualDeleteMutation';
import { menuApi } from './api';
import { menuQueryKeys } from './queryKeys';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import { cancelInitialMenuReads, menuMutationKeys } from './menuMutationKeys';

/** 菜单删除命令及其列表、详情、树缓存一致性规则。 */
export function useMenuDeleteMutation(retainFailed: (ids: string[]) => void) {
  const queryClient = useQueryClient();
  return useIndividualDeleteMutation(
    menuApi.delete,
    retainFailed,
    menuQueryKeys.detail,
    async () => {
      const keys = menuMutationKeys();
      await cancelInitialMenuReads(queryClient, keys);
      await refreshEditQueries(queryClient, keys);
    },
  );
}
