import { useQuery } from '@tanstack/react-query';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { createAccessDeniedError } from '@/domain/common/page/access/access';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { billObjectApi } from '../billObject/api';
import { billObjectAccess } from '../billObject/permissions';
import { billObjectKeys } from '../billObject/queryKeys';

/** 引用配置和资料回填共用可引用对象目录，撤权时不沿用缓存中的对象类型。 */
export function useReferenceCatalog(enabled: boolean) {
  const access = usePermissionAccess(enabled ? billObjectAccess.prefix : undefined);
  const permissions = billObjectAccess.permissions;
  const allowed = enabled && access.can(permissions.list) && access.can(permissions.detail);
  const catalog = useQuery({
    queryKey: billObjectKeys.lists(),
    queryFn: ({ signal }) => billObjectApi.list(signal),
    enabled: allowed,
    meta: { errorPresentation: 'local-initial' },
  });
  const error = !enabled
    ? null
    : (access.error ??
      (!access.loading && !allowed
        ? createAccessDeniedError('无权读取业务对象目录及详情')
        : null) ??
      getBlockingQueryError(catalog));
  return {
    records:
      allowed && !error
        ? (catalog.data?.filter((item) => item.operations.includes('REFERENCE')) ?? [])
        : [],
    loading: enabled && (access.loading || catalog.isLoading),
    fetching: allowed && catalog.isFetching,
    error,
    refresh: () => (allowed ? void catalog.refetch() : void access.refetch()),
  };
}
