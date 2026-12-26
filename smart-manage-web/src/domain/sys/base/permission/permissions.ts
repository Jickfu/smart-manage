import { defineAccessResource } from '@/domain/common/page/access/access';

export const permissionAccess = defineAccessResource('sys:base:permission', {
  list: 'listPage',
  detail: 'detail',
  usage: 'usage',
  save: 'save',
  delete: 'delete',
  select: 'select',
});
