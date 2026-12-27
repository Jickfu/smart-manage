import { lazy } from 'react';
import { definePageRegistrations } from '@/domain/common/registry/componentRegistry';
import { componentKeys } from '@/domain/common/registry/componentKeys';

export default definePageRegistrations([
  {
    componentKey: componentKeys.openApiApplication,
    featureKey: 'sys/openapi/application',
    title: '第三方应用',
    pageType: 'LIST',
    component: lazy(() => import('./application/OpenApiApplicationListPage')),
  },
  {
    componentKey: componentKeys.openApiApplicationEdit,
    featureKey: 'sys/openapi/application',
    title: '第三方应用',
    pageType: 'EDIT',
    component: lazy(() => import('./application/OpenApiApplicationEditPage')),
  },
  {
    componentKey: componentKeys.openApiCatalog,
    featureKey: 'sys/openapi/catalog',
    title: 'API 文档',
    pageType: 'LIST',
    component: lazy(() => import('./catalog/OpenApiCatalogPage')),
  },
  {
    componentKey: componentKeys.openApiCatalogDetail,
    featureKey: 'sys/openapi/catalog',
    title: 'API 文档',
    pageType: 'EDIT',
    component: lazy(() => import('./catalog/OpenApiCatalogEditPage')),
  },
  {
    componentKey: componentKeys.openApiCatalogTest,
    featureKey: 'sys/openapi/catalog',
    title: 'API 在线测试',
    pageType: 'EDIT',
    component: lazy(() => import('./catalog/OpenApiCatalogTestPage')),
  },
  {
    componentKey: componentKeys.openApiInvocation,
    featureKey: 'sys/openapi/invocation',
    title: '调用监控',
    pageType: 'LIST',
    component: lazy(() => import('./invocation/OpenApiInvocationPage')),
  },
  {
    componentKey: componentKeys.openApiInvocationDetail,
    featureKey: 'sys/openapi/invocation',
    title: '调用记录',
    pageType: 'EDIT',
    component: lazy(() => import('./invocation/OpenApiInvocationDetailPage')),
  },
]);
