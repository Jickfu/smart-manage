import { defineAccessResource } from '@/domain/common/page/access/access';

export const appWorkspaceAccess = defineAccessResource('sys:development:app-workspace', {
  list: 'listPage',
  catalog: 'catalog',
  createApp: 'createApp',
  changeStatus: 'changeStatus',
  menus: 'menus',
  saveMenus: 'saveMenus',
  applyMenus: 'applyMenus',
  groups: 'groups',
  save: 'saveGroup',
  delete: 'deleteGroup',
  move: 'move',
  relations: 'relations',
  readiness: 'readiness',
  formulaCatalog: 'formulaCatalog',
  formulas: 'formulas',
  saveFormula: 'saveFormula',
  publishFormula: 'publishFormula',
  simulateFormula: 'simulateFormula',
});
