import { defineAccessResource } from '@/domain/common/page/access/access';

export const billConversionAccess = defineAccessResource('sys:development:bill-conversion', {
  list: 'listPage',
  detail: 'detail',
  save: 'save',
  publish: 'publish',
  validate: 'validate',
  simulate: 'simulate',
  sourcePage: 'sourcePage',
  catalog: 'catalog',
  constantPage: 'constantPage',
});
