import request from '@/api/request';
import type { Result } from '@/types/api';
import type {
  InvocationStats,
  OneTimeCredential,
  OpenApiApplication,
  OpenApiApplicationForm,
  OpenApiCatalogHierarchyNode,
  OpenApiCheckItem,
  OpenApiGrantedApplication,
  OpenApiInvocation,
  OpenApiInvocationDetail,
  OpenApiListForm,
  OpenApiPageData,
  OpenApiRelease,
  OpenApiReleaseSummary,
  OpenApiTestApplication,
  OpenApiTestResult,
} from './types';

const post = <T>(url: string, data: unknown, signal?: AbortSignal) =>
  request.post<Result<T>>(url, data, { signal }).then((response) => response.data.data);

export const openApiPlatformApi = {
  applicationList: (form: OpenApiListForm) =>
    post<OpenApiPageData<OpenApiApplication>>('/sys/openapi/application/listPage', form),
  applicationDetail: (id: string) =>
    post<OpenApiApplication>('/sys/openapi/application/detail', { id }),
  applicationCheck: (id: string, signal: AbortSignal) =>
    post<OpenApiCheckItem[]>('/sys/openapi/application/check', { id }, signal),
  applicationSave: (form: OpenApiApplicationForm) =>
    post<string>('/sys/openapi/application/save', form),
  applicationEnable: (form: { id: string; version: number; enabled: boolean }) =>
    post<void>('/sys/openapi/application/enable', form),
  credentialCreate: (form: { applicationId: string; name: string; expiresAt?: string }) =>
    post<OneTimeCredential>('/sys/openapi/credential/create', form),
  credentialEnable: (form: { id: string; version: number; enabled: boolean }) =>
    post<void>('/sys/openapi/credential/enable', form),
  catalogList: (form: OpenApiListForm) =>
    post<OpenApiPageData<OpenApiReleaseSummary>>('/sys/openapi/catalog/listPage', form),
  catalogHierarchy: () =>
    request
      .get<Result<OpenApiCatalogHierarchyNode[]>>('/sys/openapi/catalog/hierarchy')
      .then((response) => response.data.data),
  catalogDetail: (id: string) => post<OpenApiRelease>('/sys/openapi/catalog/detail', { id }),
  catalogApplications: (id: string, signal: AbortSignal) =>
    post<OpenApiGrantedApplication[]>('/sys/openapi/catalog/applications', { id }, signal),
  catalogStatus: (form: { id: string; version: number; status: 'PUBLISHED' | 'OFFLINE' }) =>
    post<void>('/sys/openapi/catalog/status', form),
  catalogExport: (ids: string[]) =>
    request
      .post<Blob>('/sys/openapi/catalog/export', { ids }, { responseType: 'blob' })
      .then((response) => response.data),
  catalogTestApplications: (id: string) =>
    post<OpenApiTestApplication[]>('/sys/openapi/catalog/test/applications', { id }),
  catalogTestExecute: (form: {
    releaseId: string;
    applicationId: string;
    applicationVersion: number;
    requestJson: string;
  }) => post<OpenApiTestResult>('/sys/openapi/catalog/test/execute', form),
  invocationList: (form: OpenApiListForm) =>
    post<OpenApiPageData<OpenApiInvocation>>('/sys/openapi/invocation/listPage', form),
  invocationDetail: (id: string, requestTime: string) =>
    post<OpenApiInvocationDetail>('/sys/openapi/invocation/detail', { id, requestTime }),
  invocationStats: () =>
    request
      .get<Result<InvocationStats>>('/sys/openapi/invocation/stats')
      .then((response) => response.data.data),
};
