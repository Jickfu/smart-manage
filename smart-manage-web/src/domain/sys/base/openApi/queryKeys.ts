export const openApiQueryKeys = {
  all: ['sys', 'base', 'openapi'] as const,
  applications: () => [...openApiQueryKeys.all, 'applications'] as const,
  applicationRecords: () => [...openApiQueryKeys.applications(), 'records'] as const,
  applicationList: (scope: unknown) =>
    [...openApiQueryKeys.applicationRecords(), 'list', scope] as const,
  applicationDetail: (id?: string) =>
    [...openApiQueryKeys.applicationRecords(), 'detail', id] as const,
  // 应用保存、授权调整及启停都必须让已打开试调页重新读取候选。
  testApplicationLists: () => [...openApiQueryKeys.applications(), 'test-applications'] as const,
  testApplications: (releaseId?: string) =>
    [...openApiQueryKeys.testApplicationLists(), releaseId] as const,
  catalog: () => [...openApiQueryKeys.all, 'catalog'] as const,
  catalogList: (scope: unknown) => [...openApiQueryKeys.catalog(), 'list', scope] as const,
  catalogDetail: (id?: string) => [...openApiQueryKeys.catalog(), 'detail', id] as const,
  invocations: () => [...openApiQueryKeys.all, 'invocations'] as const,
  invocationList: (scope: unknown) => [...openApiQueryKeys.invocations(), 'list', scope] as const,
  invocationDetail: (id?: string, requestTime?: string) =>
    [...openApiQueryKeys.invocations(), 'detail', id, requestTime] as const,
  stats: () => [...openApiQueryKeys.invocations(), 'stats'] as const,
};
