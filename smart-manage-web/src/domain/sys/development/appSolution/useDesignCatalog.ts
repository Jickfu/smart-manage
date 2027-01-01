import { useQuery } from '@tanstack/react-query';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { createAccessDeniedError } from '@/domain/common/page/access/access';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { billDesignApi } from '../billDesign/api';
import { billDesignKeys } from '../billDesign/queryKeys';
import { billDesignAccess } from '../billDesign/permissions';

export function useDesignCatalog(enabled: boolean) {
  const access = usePermissionAccess(enabled ? billDesignAccess.prefix : undefined);
  const allowed = enabled && access.can(billDesignAccess.permissions.catalog);
  const query = useQuery({
    queryKey: billDesignKeys.catalog(),
    queryFn: ({ signal }) => billDesignApi.catalog(signal),
    enabled: allowed,
    meta: { errorPresentation: 'local-initial' },
  });
  const loading = access.loading || isInitialQueryPending(query);
  const error =
    access.error ??
    (enabled && !loading && !allowed ? createAccessDeniedError('无权查询应用与插件目录') : null) ??
    getBlockingQueryError(query);
  return {
    loading,
    error,
    backfill: access.can(billDesignAccess.permissions.backfill),
    data: allowed && !error ? query.data : undefined,
    refresh: () => (allowed ? void query.refetch() : void access.refetch()),
  };
}
