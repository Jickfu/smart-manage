import { workspaceRoot } from '../queryKeys';
import { post } from '../workspaceRequest';
import type {
  ExecutePlan,
  PlanDetail,
  PlanForm,
  PlanRevision,
  PlanSummary,
  ReleaseCatalog,
  ReleaseMode,
} from './types';

export const releaseApi = {
  catalog: (application: string, mode: ReleaseMode, signal: AbortSignal) =>
    post<ReleaseCatalog>('release/catalog', { application, mode }, signal),
  list: (application: string, signal: AbortSignal) =>
    post<PlanSummary[]>('release/list', { application }, signal),
  open: (id: string, signal: AbortSignal) => post<PlanDetail>('release/open', { id }, signal),
  save: (form: PlanForm) => post<PlanDetail>('release/save', form),
  check: (revision: PlanRevision) => post<PlanDetail>('release/check', revision),
  execute: (command: ExecutePlan) => post<PlanDetail>('release/execute', command),
};

export function releaseKeys(subject: readonly unknown[]) {
  const root = [...workspaceRoot, ...subject, 'release'];
  return {
    lists: [...root, 'list'],
    list: (application: string) => [...root, 'list', application],
    catalog: (application: string, mode: ReleaseMode) => [...root, 'catalog', application, mode],
    detail: (id: string) => [...root, 'detail', id],
  };
}
