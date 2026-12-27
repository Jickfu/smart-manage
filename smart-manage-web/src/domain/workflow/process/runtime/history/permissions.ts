import { defineAccessResource } from '@/domain/common/page/access/access';

export const historyAccess = defineAccessResource('workflow:process:history', {
  listPage: 'listPage',
});
