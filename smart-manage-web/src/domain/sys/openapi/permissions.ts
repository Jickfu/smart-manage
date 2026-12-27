import { defineAccessResource } from '@/domain/common/page/access/access';

export const openApiApplicationAccess = defineAccessResource('sys:openapi:application', {
  listPage: 'listPage',
  detail: 'detail',
  save: 'save',
  enable: 'enable',
  credential: 'credential',
  grant: 'grant',
});

export const openApiCatalogAccess = defineAccessResource('sys:openapi:catalog', {
  listPage: 'listPage',
  save: 'publish',
  publish: 'publish',
  test: 'test',
});

export const openApiCatalogTestAccess = defineAccessResource('sys:openapi:catalog', {
  save: 'test',
});

export const openApiInvocationAccess = defineAccessResource('sys:openapi:invocation', {
  listPage: 'listPage',
  save: 'listPage',
});
