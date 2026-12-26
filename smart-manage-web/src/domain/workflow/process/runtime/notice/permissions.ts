import { defineAccessResource } from '@/domain/common/page/access/access';

export const noticeAccess = defineAccessResource('workflow:process:notice', {
  listPage: 'listPage',
  retry: 'retry',
});
