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
    post<OpenApiPageData<OpenApiApplication>>('/sys/base/openapi/application/listPage', form),
  applicationDetail: (id: string) =>
    post<OpenApiApplication>('/sys/base/openapi/application/detail', { id }),
  applicationCheck: (id: string, signal: AbortSignal) =>
    post<OpenApiCheckItem[]>('/sys/base/openapi/application/check', { id }, signal),
  applicationSave: (form: OpenApiApplicationForm) =>
    post<string>('/sys/base/openapi/application/save', form),
  applicationEnable: (form: { id: string; version: number; enabled: boolean }) =>
    post<void>('/sys/base/openapi/application/enable', form),
  credentialCreate: (form: { applicationId: string; name: string; expiresAt?: string }) =>
    post<OneTimeCredential>('/sys/base/openapi/credential/create', form),
  credentialEnable: (form: { id: string; version: number; enabled: boolean }) =>
    post<void>('/sys/base/openapi/credential/enable', form),
  catalogList: (form: OpenApiListForm) =>
    post<OpenApiPageData<OpenApiReleaseSummary>>('/sys/base/openapi/catalog/listPage', form),
  catalogHierarchy: () =>
    request
      .get<Result<OpenApiCatalogHierarchyNode[]>>('/sys/base/openapi/catalog/hierarchy')
      .then((response) => response.data.data),
  catalogDetail: (id: string) => post<OpenApiRelease>('/sys/base/openapi/catalog/detail', { id }),
  catalogApplications: (id: string, signal: AbortSignal) =>
    post<OpenApiGrantedApplication[]>('/sys/base/openapi/catalog/applications', { id }, signal),
  catalogStatus: (form: { id: string; version: number; status: 'PUBLISHED' | 'OFFLINE' }) =>
    post<void>('/sys/base/openapi/catalog/status', form),
  catalogExport: (ids: string[]) =>
    request
      .post<Blob>('/sys/base/openapi/catalog/export', { ids }, { responseType: 'blob' })
      .then((response) => response.data),
  catalogTestApplications: (id: string) =>
    post<OpenApiTestApplication[]>('/sys/base/openapi/catalog/test/applications', { id }),
  catalogTestExecute: (form: {
    releaseId: string;
    applicationId: string;
    applicationVersion: number;
    requestJson: string;
  }) => post<OpenApiTestResult>('/sys/base/openapi/catalog/test/execute', form),
  invocationList: (form: OpenApiListForm) =>
    post<OpenApiPageData<OpenApiInvocation>>('/sys/base/openapi/invocation/listPage', form),
  invocationDetail: (id: string, requestTime: string) =>
    post<OpenApiInvocationDetail>('/sys/base/openapi/invocation/detail', { id, requestTime }),
  invocationStats: () =>
    request
      .get<Result<InvocationStats>>('/sys/base/openapi/invocation/stats')
      .then((response) => response.data.data),
};
