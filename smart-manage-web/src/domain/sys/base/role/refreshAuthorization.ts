import type { QueryClient } from '@tanstack/react-query';
import { appQueryKeys } from '../app/queryKeys';
import { menuQueryKeys } from '../menu/queryKeys';
import { quickLaunchQueryKeys } from '../user/quickLaunchApi';

/** 授权变更后同步反查数据；涉及当前会话时同时刷新入口与按钮。 */
export function refreshAuthorization(client: QueryClient, currentSession = true) {
  const keys = currentSession
    ? [
        ['current-user-permissions'],
        appQueryKeys.domainApps(),
        menuQueryKeys.userMenus(),
        quickLaunchQueryKeys.all,
      ]
    : [];
  return Promise.all(
    [['authorization-query'], ...keys].map((queryKey) =>
      client.invalidateQueries({ queryKey }, { throwOnError: true }),
    ),
  );
}
