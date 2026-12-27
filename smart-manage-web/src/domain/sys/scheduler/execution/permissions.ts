import { defineAccessResource } from '@/domain/common/page/access/access';

export const executionAccess = defineAccessResource('sys:scheduler:execution', {
  list: 'listPage',
  detail: 'detail',
});
