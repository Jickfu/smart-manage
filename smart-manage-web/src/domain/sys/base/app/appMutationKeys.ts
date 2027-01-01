import type { QueryClient, QueryKey } from '@tanstack/react-query';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import { workspaceRoot } from '@/domain/sys/development/appWorkspace/queryKeys';
import { reportRoot } from '@/domain/sys/development/report/queryKeys';
import { appSolutionKeys } from '@/domain/sys/development/appSolution/queryKeys';
import { billDesignKeys } from '@/domain/sys/development/billDesign/queryKeys';
import { executionQueryKeys } from '@/domain/sys/scheduler/execution/queryKeys';
import { jobQueryKeys } from '@/domain/sys/scheduler/job/queryKeys';
import { basicDataQueryKeys } from '../basicData/queryKeys';
import { domainQueryKeys } from '../domain/queryKeys';
import { featureQueryKeys } from '../feature/queryKeys';
import { cancelInitialMenuReads } from '../menu/menuMutationKeys';
import { menuQueryKeys } from '../menu/queryKeys';
import { numberRuleQueryKeys } from '../numberRule/queryKeys';
import { permissionQueryKeys } from '../permission/queryKeys';
import { roleQueryKeys } from '../role/queryKeys';
import { sysParamQueryKeys } from '../sysParam/queryKeys';
import { quickLaunchQueryKeys } from '../user/quickLaunchApi';
import { appQueryKeys } from './queryKeys';

// 已发布的单据既是角色数据范围资源，也会随应用、领域的启停变更可用状态。
export const scopeResourceKeys = [
  roleQueryKeys.dataScopeWorkspaces(),
  ['authorization-query', 'user'],
] as const;
export const numberCatalogKeys = [
  numberRuleQueryKeys.references(),
  numberRuleQueryKeys.lists(),
  ['ref-selector', numberRuleQueryKeys.references()],
] as const;

// 快速发起与设计目录都依赖可用的领域和应用。只刷新目录，不重载设计草稿。
const availableAppKeys = [
  quickLaunchQueryKeys.all,
  billDesignKeys.catalog(),
  workspaceRoot,
  reportRoot,
  ...scopeResourceKeys,
] as const;
const entryKeys = [menuQueryKeys.userMenus(), ...availableAppKeys] as const;

// 管理目录包含停用项，只有名称、排序或归属变更才需要同步这些独立查询。
const catalogKeys = [
  appQueryKeys.all,
  featureQueryKeys.all,
  permissionQueryKeys.catalog(),
  menuQueryKeys.catalog(),
  roleQueryKeys.permissionWorkspaces(),
  ...numberCatalogKeys,
  sysParamQueryKeys.directory(),
  jobQueryKeys.catalog(),
  // 执行目录使用当前名称，列表字段与详情展示执行时快照。
  executionQueryKeys.catalog(),
  ['ref-selector', 'sys-base-app'],
  ['ref-selector', ['sys-permission-owner']],
  ['ref-selector', ['sys-param-feature']],
] as const;

export const appSaveKeys = [
  ...catalogKeys,
  ...entryKeys,
  appSolutionKeys.details(),
  menuQueryKeys.trees(),
  menuQueryKeys.details(),
  permissionQueryKeys.lists(),
  permissionQueryKeys.details(),
  sysParamQueryKeys.lists(),
  [...jobQueryKeys.all, 'list'],
  [...jobQueryKeys.all, 'detail'],
  jobQueryKeys.classes(),
  ['authorization-query', 'usage'],
  ['ref-selector', 'sys-menu-app'],
  ['ref-selector', 'scheduler-job-class'],
] as const;

/** 仅按领域汇总执行记录时依赖应用的当前归属。显式匹配空 appId，排除按应用 ID 查历史的页签。 */
export function appSaveKeysForDomain(previous: string | undefined, next: string) {
  if (!previous || previous === next) return appSaveKeys;
  return [
    ...appSaveKeys,
    executionQueryKeys.list({ domainId: previous, appId: undefined }),
    executionQueryKeys.list({ domainId: next, appId: undefined }),
  ];
}

export const domainSaveKeys = [
  ...catalogKeys,
  domainQueryKeys.lists(),
  basicDataQueryKeys.tree(),
  basicDataQueryKeys.categories(),
  ...availableAppKeys,
  ['ref-selector', 'sys-domain'],
  ['ref-selector', domainQueryKeys.enabledSelector],
] as const;

export const appEnabledKeys = [appQueryKeys.all, ...entryKeys] as const;
export const domainEnabledKeys = [
  domainQueryKeys.lists(),
  ['ref-selector', domainQueryKeys.enabledSelector],
  appQueryKeys.domainApps(),
  ...entryKeys,
] as const;

export async function refreshAppQueries(client: QueryClient, keys: readonly QueryKey[]) {
  await cancelInitialMenuReads(client, keys);
  await refreshEditQueries(client, keys);
}
