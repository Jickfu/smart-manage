import { defineAccessResource } from '@/domain/common/page/access/access';

export const monitorAccess = defineAccessResource('workflow:process:task-monitor', {
  listPage: 'listPage',
  reassign: 'reassign',
});
