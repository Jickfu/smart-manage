import { defineAccessResource } from '@/domain/common/page/access/access';

export const appWorkspaceAccess = defineAccessResource('sys:development:app-workspace', {
  list: 'listPage',
  catalog: 'catalog',
  groups: 'groups',
  save: 'saveGroup',
  delete: 'deleteGroup',
  move: 'move',
  relations: 'relations',
});
