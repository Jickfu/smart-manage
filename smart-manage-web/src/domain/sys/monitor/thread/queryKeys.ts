export const threadDiagnosticQueryKeys = {
  all: ['sys', 'monitor', 'thread'] as const,
  list: (instanceId?: string, startupId?: string) =>
    ['sys', 'monitor', 'thread', 'list', instanceId, startupId] as const,
  detail: (instanceId?: string, startupId?: string, threadId?: number) =>
    ['sys', 'monitor', 'thread', 'detail', instanceId, startupId, threadId] as const,
};
