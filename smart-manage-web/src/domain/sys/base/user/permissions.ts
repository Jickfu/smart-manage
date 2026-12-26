import { defineAccessResource } from '@/domain/common/page/access/access';

export const userAccess = defineAccessResource('sys:base:user', {
  list: 'listPage',
  detail: 'detail',
  save: 'save',
  delete: 'delete',
  enable: 'enable',
  disable: 'disable',
  assignRoles: 'assignRoles',
  effectivePermissions: 'effectivePermissions',
  resetPassword: 'resetPassword',
  temporaryLogin: 'temporaryLogin',
  readSensitive: 'sensitive:read',
  import: 'import',
  export: 'export',
});
