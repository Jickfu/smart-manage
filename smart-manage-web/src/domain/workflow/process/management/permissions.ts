import { defineAccessResource } from '@/domain/common/page/access/access';
export const managementAccess = defineAccessResource('workflow:process:management', {
  list: 'listPage',
  detail: 'detail',
  save: 'save',
  enable: 'enable',
});
