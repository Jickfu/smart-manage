import type { View } from './types';
const root = ['sys', 'development', 'appSolution'] as const;
export const appSolutionKeys = {
  all: root,
  lists: () => [...root, 'list'] as const,
  view: (view: View) => [...appSolutionKeys.lists(), view] as const,
  execution: (requestId: string) =>
    [...appSolutionKeys.view('history'), 'request', requestId] as const,
  details: () => [...root, 'detail'] as const,
  detail: (id: string) => [...appSolutionKeys.details(), id] as const,
  candidate: (key: string) => [...root, 'candidate', key] as const,
  catalog: () => [...root, 'catalog'] as const,
};
