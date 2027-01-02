import type { WorkspaceAccess } from '../appWorkspace/useWorkspaceAccess';
import type { SolutionConflict } from './types';

export function canInspect(access: WorkspaceAccess, item: SolutionConflict) {
  if (access.error || access.loading || item.localVersion === 0) return false;
  if (item.kind === 'PRINT') return access.reports.catalog && access.reports.print;
  if (item.kind === 'HOME') return access.reports.catalog && access.reports.home;
  return access.canOpen(item.kind);
}
