import type { ExecutionScope } from '../common/schedulerScope';

export const executionQueryKeys = {
  all: ['sys', 'scheduler', 'execution'] as const,
  list: (scope: ExecutionScope) => [...executionQueryKeys.all, 'list', scope] as const,
  catalog: () => [...executionQueryKeys.all, 'catalog'] as const,
  detail: (id: string | undefined, startTime: string | undefined) =>
    [...executionQueryKeys.all, 'detail', id, startTime] as const,
};
