import { ApiError } from '@/api/ApiError';
import { createAccessDeniedError, type AccessResource } from '@/domain/common/page/access/access';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';

type OfficeResource = AccessResource<{
  list: string;
  detail: string;
  save: string;
  submit?: string;
}>;

/** 办公单据的列表、原单读取与新增独立授权，授权失效后不能沿用查询缓存。 */
export function useOfficeAccess(resource: OfficeResource, mode: 'list' | 'detail' | 'create') {
  const access = usePermissionAccess(resource.prefix);
  const { list, detail, save, submit } = resource.permissions;
  const canView = access.can(detail);
  const canWrite = access.can(save) || Boolean(submit && access.can(submit));
  const allowed = { list: access.can(list), detail: canView, create: canWrite }[mode];
  const deniedMessage = {
    list: '没有查看单据列表的权限',
    detail: '没有查看单据详情的权限',
    create: '没有新增单据的权限',
  }[mode];
  const error =
    access.error ?? (!access.loading && !allowed ? createAccessDeniedError(deniedMessage) : null);
  return { ...access, canView, canWrite, allowed, error };
}

export function createOrgChangeError() {
  return new ApiError({
    source: 'API',
    feedbackLevel: 'WARNING',
    message: '任职组织已变化，请切回原组织或重新新建',
  });
}
