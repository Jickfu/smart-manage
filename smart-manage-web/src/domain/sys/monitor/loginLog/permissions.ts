import { defineAccessResource } from '@/domain/common/page/access/access';

export const loginLogAccess = defineAccessResource('sys:log:login', {
  list: 'listPage',
  detail: 'detail',
});
