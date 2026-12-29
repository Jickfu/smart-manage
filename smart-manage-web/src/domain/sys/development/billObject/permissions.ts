import { defineAccessResource } from '@/domain/common/page/access/access';

export const billObjectAccess = defineAccessResource('sys:development:bill-object', {
  list: 'list',
  detail: 'detail',
});
