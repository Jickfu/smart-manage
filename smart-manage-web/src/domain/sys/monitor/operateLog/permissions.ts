import { defineAccessResource } from '@/domain/common/page/access/access';

export const operateLogAccess = defineAccessResource('sys:log:operate', {
  list: 'listPage',
  detail: 'detail',
});
