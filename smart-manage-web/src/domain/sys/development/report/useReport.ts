import { isResourceUnavailable } from '@/api/queryErrorFeedback';
import { useQueryClient } from '@tanstack/react-query';
import { useHomeQuery } from '@/domain/common/home/useHomeQuery';
import { createAccessDeniedError } from '@/domain/common/page/access/access';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { useUserStore } from '@/stores/user';
import { reportApi } from './api';
import { reportAccess } from './permissions';
import { reportRoot } from './queryKeys';
import type { ReportQuery } from './types';

export function useReportScope() {
  const user = useUserStore((state) => state.userInfo);
  return [...reportRoot, user?.id, user?.currentOrgId] as const;
}

/** 首页和报表共享相同条件的一次统计。切回页面先按当前授权重查，失败时不显示上一次结果。 */
export function useReport(params: ReportQuery, active: boolean) {
  const scope = useReportScope();
  const client = useQueryClient();
  const resource = reportAccess(params.reportKey);
  const access = usePermissionAccess(active ? resource.prefix : undefined);
  const allowed = active && access.can(resource.permissions.query);
  const queryKey = [...scope, 'query', params, access.dataUpdatedAt];
  const query = useHomeQuery({
    queryKey,
    queryFn: ({ signal }) => reportApi.query(params, signal),
    enabled: allowed,
    gcTime: 0,
    staleTime: 0,
    retry: false,
  });
  const denied = active && !access.loading && !access.error && !allowed;
  const error =
    access.error ?? (denied ? createAccessDeniedError('没有当前报表的查询权限') : query.error);
  return {
    // 明细明确失效时先丢弃整个快照，重新按实时授权读取汇总，避免刷新失败仍显示旧值。
    recheck: () => void client.resetQueries({ queryKey, exact: true }),
    data: allowed && !error && query.fetchStatus === 'idle' ? query.data : undefined,
    refreshing: access.loading || query.isFetching,
    canPrint: allowed && access.can(resource.permissions.print),
    canExport: allowed && access.can(resource.permissions.export),
    error,
    denied: denied || isResourceUnavailable(error),
    refresh: () => (allowed ? void query.refetch() : void access.refetch()),
  };
}
