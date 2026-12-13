export const slowSqlQueryKeys = {
  all: ['sys', 'monitor', 'slow-sql'] as const,
  snapshot: (instanceId?: string) =>
    ['sys', 'monitor', 'slow-sql', 'snapshot', instanceId] as const,
};
