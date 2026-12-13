export const slowSqlQueryKeys = {
  all: ['sys', 'monitor', 'slow-sql'] as const,
  snapshot: (instanceId?: string, startupId?: string) =>
    ['sys', 'monitor', 'slow-sql', 'snapshot', instanceId, startupId] as const,
};
