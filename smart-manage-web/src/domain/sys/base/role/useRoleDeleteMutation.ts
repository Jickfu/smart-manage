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
      await Promise.all([
        // 重置时通知保活中的详情、数据范围和授权窗口，不能连带清空其他角色的草稿。
        ...ids.flatMap((id) => [
          queryClient.resetQueries({ queryKey: roleQueryKeys.detail(id) }),
          queryClient.resetQueries({ queryKey: roleQueryKeys.permissionWorkspace(id) }),
          queryClient.resetQueries({ queryKey: roleQueryKeys.dataScopeWorkspace(id) }),
        ]),
        queryClient.invalidateQueries({ queryKey: roleQueryKeys.lists() }),
        queryClient.invalidateQueries({ queryKey: permissionQueryKeys.all }),
        queryClient.invalidateQueries({ queryKey: ['authorization-query'] }),
      ]);
      feedback.success('删除成功');
      await onSuccess();
    },
  });
}
