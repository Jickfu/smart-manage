import { defineAccessResource } from '@/domain/common/page/access/access';
export const designAccess = defineAccessResource('workflow:process:design', {
  list: 'listPage',
  detail: 'detail',
  save: 'save',
  delete: 'delete',
  publish: 'publish',
});
