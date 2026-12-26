import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useQueryClient } from '@tanstack/react-query';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { permissionQueryKeys } from '@/domain/sys/base/permission/queryKeys';
import { roleApi } from './api';
import { roleQueryKeys } from './queryKeys';

/** 角色删除命令及其缓存一致性规则。 */
export function useRoleDeleteMutation(onSuccess: () => void | Promise<void>) {
  const feedback = useOperationFeedback();
  const queryClient = useQueryClient();
  return useCommandMutation({
    mutationFn: (ids: string[]) => roleApi.deleteBatch(ids),
    onSuccess: async (_, ids) => {
      for (const id of ids) {
        // 详情前缀包含该角色的数据范围页，其他角色的缓存和草稿必须保留。
        queryClient.removeQueries({ queryKey: roleQueryKeys.detail(id) });
        queryClient.removeQueries({ queryKey: roleQueryKeys.permissionWorkspace(id) });
      }
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: roleQueryKeys.lists() }),
        queryClient.invalidateQueries({ queryKey: permissionQueryKeys.all }),
        queryClient.invalidateQueries({ queryKey: ['authorization-query'] }),
      ]);
      feedback.success('删除成功');
      await onSuccess();
    },
  });
}
