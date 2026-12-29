import { useQuery } from '@tanstack/react-query';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { createAccessDeniedError } from '@/domain/common/page/access/access';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import { billObjectApi } from '../billObject/api';
import { billObjectAccess } from '../billObject/permissions';
import { billObjectKeys } from '../billObject/queryKeys';
import type { BillObjectSummary } from '../billObject/types';
import { billConversionAccess } from './permissions';

const empty: BillObjectSummary[] = [];

/** 转换规则和对象目录分别鉴权，撤权时同步隐藏缓存中的对象和配置。 */
export function useConversionDirectory(mode: 'list' | 'create' | 'detail') {
  const administrator = useUserStore(selectIsAdministrator);
  const access = usePermissionAccess(administrator ? billConversionAccess.prefix : undefined);
  const directory = usePermissionAccess(administrator ? billObjectAccess.prefix : undefined);
  const permissions = billConversionAccess.permissions;
  const authorized =
    administrator &&
    directory.can(billObjectAccess.permissions.list) &&
    (mode === 'list'
      ? access.can(permissions.list)
      : directory.can(billObjectAccess.permissions.detail) &&
        access.can(permissions.catalog) &&
        access.can(mode === 'create' ? permissions.save : permissions.detail));
  const query = useQuery({
    queryKey: billObjectKeys.lists(),
    queryFn: ({ signal }) => billObjectApi.list(signal),
    enabled: authorized,
    meta: { errorPresentation: 'local-initial' },
  });
  const loading = access.loading || directory.loading || isInitialQueryPending(query);
  const error =
    access.error ??
    directory.error ??
    (!loading && !authorized ? createAccessDeniedError('无权访问单据转换或业务对象目录') : null) ??
    getBlockingQueryError(query);
  const allowed = authorized && !error;
  return {
    can: access.can,
    allowed,
    error,
    loading,
    objects: allowed ? (query.data ?? empty) : empty,
    refresh() {
      if (authorized) void query.refetch();
      else if (administrator) {
        void access.refetch();
        void directory.refetch();
      }
    },
  };
}
