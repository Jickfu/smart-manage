import type { QueryClient, QueryKey } from '@tanstack/react-query';
import { appSolutionKeys } from '@/domain/sys/development/appSolution/queryKeys';
import { appQueryKeys } from '../app/queryKeys';
import { roleQueryKeys } from '../role/queryKeys';
import { quickLaunchQueryKeys } from '../user/quickLaunchApi';
import { menuQueryKeys } from './queryKeys';

/** 保存、启停和删除共用入口依赖。删除按项移除详情，避免刷新已删除对象。 */
export function menuMutationKeys(detailIds: string[] = []) {
  return [
    menuQueryKeys.trees(),
    menuQueryKeys.lists(),
    ...detailIds.map(menuQueryKeys.detail),
    menuQueryKeys.userMenus(),
    // 发布确认需要已应用的菜单及其摘要，未应用的工作台草稿不触发此刷新。
    appSolutionKeys.details(),
    appQueryKeys.domainApps(),
    quickLaunchQueryKeys.all,
    roleQueryKeys.permissionWorkspaces(),
    ['authorization-query', 'usage'],
    ['ref-selector', ['sys-menu-parent']],
  ] as const;
}

/** 首次加载时 refetch 会复用写入前的请求。按本次刷新范围取消，避免遗漏启停目标的详情版本。 */
export async function cancelInitialMenuReads(client: QueryClient, keys: readonly QueryKey[]) {
  await Promise.all(
    keys.map((queryKey) =>
      client.cancelQueries({
        queryKey,
        type: 'active',
        fetchStatus: 'fetching',
        predicate: (query) => query.state.data === undefined,
      }),
    ),
  );
}
