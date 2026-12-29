import { defineAccessResource } from '@/domain/common/page/access/access';

export const appSolutionAccess = defineAccessResource('sys:development:app-solution', {
  list: 'listPage',
  detail: 'detail',
  catalog: 'catalog',
  save: 'save',
  publish: 'publish',
  download: 'download',
  installed: 'installedPage',
  history: 'historyPage',
  plan: 'plan',
  install: 'install',
});
