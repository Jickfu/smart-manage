import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { useMenuNavigation } from '@/pages/workbench/useMenuNavigation';
import { executionAccess } from './permissions';

export function useExecutionNavigation(appNumber: string, active: boolean) {
  const navigate = useMenuNavigation(appNumber);
  const open = active ? navigate('execution', componentKeys.schedulerExecution) : undefined;
  const { can } = usePermissionAccess(open ? executionAccess.prefix : undefined);
  if (!open || !can(executionAccess.permissions.list)) return undefined;

  return (jobId: string) => open({ jobId });
}
