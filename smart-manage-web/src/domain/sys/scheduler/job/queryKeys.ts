import type { SchedulerScope } from '../common/schedulerScope';

export const jobQueryKeys = {
  all: ['sys', 'scheduler', 'job'] as const,
  // 首页与任务列表共享失效范围，保存或变更任务后，保活首页激活时重新读取统计。
  summary: () => [...jobQueryKeys.all, 'summary'] as const,
  list: (scope: SchedulerScope) => [...jobQueryKeys.all, 'list', scope] as const,
  catalog: () => [...jobQueryKeys.all, 'catalog'] as const,
  detail: (id?: string) => [...jobQueryKeys.all, 'detail', id] as const,
  classes: () => [...jobQueryKeys.all, 'classes'] as const,
  cronPreview: (expression: string) => [...jobQueryKeys.all, 'cron-preview', expression] as const,
  createNewData: () => [...jobQueryKeys.all, 'create-new-data'] as const,
};
