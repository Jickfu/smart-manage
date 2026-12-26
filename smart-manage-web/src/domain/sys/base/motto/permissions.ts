import { defineAccessResource } from '@/domain/common/page/access/access';

export const mottoAccess = defineAccessResource('sys:base:motto', {
  list: 'listPage',
  detail: 'detail',
  save: 'save',
  delete: 'delete',
});
