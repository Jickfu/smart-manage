import { defineAccessResource } from '@/domain/common/page/access/access';

export const billDesignAccess = defineAccessResource('sys:base:bill-design', {
  list: 'list',
  detail: 'detail',
  save: 'save',
  plan: 'plan',
  publish: 'publish',
  catalog: 'catalog',
});
