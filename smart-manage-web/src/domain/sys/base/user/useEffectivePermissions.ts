import { skipToken, useQuery } from '@tanstack/react-query';
import { authorizationQuery, type UserPermissions } from '../role/authorizationQuery';

/** 投用检查和有效权限弹窗使用相同的任职快照。未指定组织时由服务端选择主职。 */
export function useEffectivePermissions(userId?: string, orgId?: string, active = true) {
  return useQuery({
    queryKey: ['authorization-query', 'user', userId, orgId],
    queryFn: userId ? () => authorizationQuery.effectivePermissions(userId, orgId) : skipToken,
    enabled: active && !!userId,
    meta: { errorPresentation: 'local-initial' },
    gcTime: 0,
  });
}

export function assignmentOptions(user: UserPermissions) {
  return user.assignments.map((item) => ({
    value: item.orgId,
    label:
      item.orgName +
      (item.primaryAssignment ? '（主职）' : '') +
      (item.archived ? '（封存）' : !item.enabled ? '（停用）' : ''),
  }));
}
