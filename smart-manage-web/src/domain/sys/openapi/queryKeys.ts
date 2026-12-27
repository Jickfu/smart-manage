export const openApiQueryKeys = {
  all: ['sys', 'openapi'] as const,
  home: () => [...openApiQueryKeys.all, 'home'] as const,
  homeApplications: () => [...openApiQueryKeys.home(), 'applications'] as const,
  homeCatalog: () => [...openApiQueryKeys.home(), 'catalog'] as const,
  homeInvocations: () => [...openApiQueryKeys.home(), 'invocations'] as const,
  applications: () => [...openApiQueryKeys.all, 'applications'] as const,
  applicationRecords: () => [...openApiQueryKeys.applications(), 'records'] as const,
  applicationLists: () => [...openApiQueryKeys.applicationRecords(), 'list'] as const,
  applicationList: (scope: unknown) => [...openApiQueryKeys.applicationLists(), scope] as const,
  applicationDetail: (id?: string) =>
    [...openApiQueryKeys.applicationRecords(), 'detail', id] as const,
  applicationCheck: (id: string) =>
    [...openApiQueryKeys.applicationRecords(), 'check', id] as const,
  // 应用保存、授权调整及启停都必须让已打开试调页重新读取候选。
  testApplicationLists: () => [...openApiQueryKeys.applications(), 'test-applications'] as const,
  // 另一工作台下线后，本地重新发布时试调页可能始终显示已发布。按发布记录版本隔离旧候选及在途请求。
  testApplications: (releaseId: string | undefined, version: number | undefined) =>
    [...openApiQueryKeys.testApplicationLists(), releaseId, version] as const,
  catalog: () => [...openApiQueryKeys.all, 'catalog'] as const,
  catalogLists: () => [...openApiQueryKeys.catalog(), 'list'] as const,
  catalogList: (scope: unknown) => [...openApiQueryKeys.catalogLists(), scope] as const,
  catalogDetail: (id?: string) => [...openApiQueryKeys.catalog(), 'detail', id] as const,
  grantedApplicationLists: () => [...openApiQueryKeys.applications(), 'granted'] as const,
  catalogApplications: (releaseId: string) =>
    [...openApiQueryKeys.grantedApplicationLists(), releaseId] as const,
  invocations: () => [...openApiQueryKeys.all, 'invocations'] as const,
  invocationList: (scope: unknown) => [...openApiQueryKeys.invocations(), 'list', scope] as const,
  invocationDetail: (id?: string, requestTime?: string) =>
    [...openApiQueryKeys.invocations(), 'detail', id, requestTime] as const,
  stats: () => [...openApiQueryKeys.invocations(), 'stats'] as const,
};
