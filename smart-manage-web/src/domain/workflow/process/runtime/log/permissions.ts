import { defineAccessResource } from '@/domain/common/page/access/access';

export const logAccess = defineAccessResource('workflow:process:log', { listPage: 'listPage' });
