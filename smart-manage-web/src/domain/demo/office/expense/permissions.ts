import { defineAccessResource } from '@/domain/common/page/access/access';
export const expenseAccess = defineAccessResource('demo:office:expense', {
  list: 'listPage',
  detail: 'detail',
  save: 'save',
});
