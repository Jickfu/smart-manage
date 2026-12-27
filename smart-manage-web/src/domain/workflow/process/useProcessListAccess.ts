import { createAccessDeniedError, type AccessResource } from '@/domain/common/page/access/access';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';

/** 实例、历史、流转日志等可共享详情入口，列表读取仍需逐项独立授权。 */
export function useProcessListAccess(
  resource: AccessResource<{ list: string } | { listPage: string }>,
) {
  const access = usePermissionAccess(resource.prefix);
  const { permissions } = resource;
  const canList = access.can('list' in permissions ? permissions.list : permissions.listPage);
  const error =
    access.error ??
    (!access.loading && !canList ? createAccessDeniedError('没有查看此列表的权限') : null);
  return { ...access, canList, error };
}
