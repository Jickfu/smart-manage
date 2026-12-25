import { defineAccessResource } from '@/domain/common/page/access/access';

export const instanceAccess = defineAccessResource('workflow:process:instance', {
  listPage: 'listPage',
  detail: 'detail',
  suspend: 'suspend',
  resume: 'resume',
  terminate: 'terminate',
});
