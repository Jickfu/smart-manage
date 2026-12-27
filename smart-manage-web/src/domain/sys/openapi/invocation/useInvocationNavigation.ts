import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { useMenuNavigation } from '@/pages/workbench/useMenuNavigation';
import { openApiInvocationAccess } from '../permissions';

type InvocationTarget = { scopeLabel: string } & (
  | { applicationId: string }
  | { operationKey: string }
);

export function useInvocationNavigation(appNumber: string, active: boolean) {
  const navigate = useMenuNavigation(appNumber);
  const open = active ? navigate('openapi_invocation', componentKeys.openApiInvocation) : undefined;
  const { can } = usePermissionAccess(open ? openApiInvocationAccess.prefix : undefined);
  if (!open || !can(openApiInvocationAccess.permissions.listPage)) return undefined;

  return (target: InvocationTarget) => open(target);
}
