import { useQuery } from '@tanstack/react-query';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { createListTabKey } from '@/domain/common/page/tab/tabKeys';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { getRegisteredTabTitle } from '@/domain/common/registry/componentRegistry';
import { getUserMenusByAppNumber } from '@/domain/sys/base/menu/api';
import { menuQueryKeys } from '@/domain/sys/base/menu/queryKeys';
import { findMenuEntry } from '@/pages/workbench/menuNavigation';
import { useWorkbenchStore } from '@/stores/workbench';
import { generateUUID } from '@/utils';
import { openApiInvocationAccess } from './permissions';

const componentKey = componentKeys.openApiInvocation;
type InvocationTarget = { scopeLabel: string } & (
  | { applicationId: string }
  | { operationKey: string }
);

/** 复用工作台已授权菜单，应用与文档的权限均不能代替调用监控权限。 */
export function useInvocationNavigation(appNumber: string, active: boolean) {
  const menus = useQuery({
    queryKey: menuQueryKeys.userByApp(appNumber),
    queryFn: () => getUserMenusByAppNumber(appNumber),
    enabled: false,
  });
  const entry =
    active && menus.isSuccess ? findMenuEntry(menus.data.routes ?? [], 'openapi_invocation') : null;
  const available =
    entry?.targetType === 'INTERNAL_PAGE' && entry.component?.trim() === componentKey;
  const { can } = usePermissionAccess(available ? openApiInvocationAccess.prefix : undefined);
  if (!available || !can(openApiInvocationAccess.permissions.listPage)) return undefined;

  return (target: InvocationTarget) => {
    const store = useWorkbenchStore.getState();
    const tab = {
      key: createListTabKey(componentKey),
      componentKey,
      pageType: 'LIST' as const,
      closable: true,
      context: { ...target, revision: generateUUID() },
    };
    const result = store.addContentTab(appNumber, {
      ...tab,
      label: getRegisteredTabTitle(componentKey, tab.pageType),
    });
    // 显式再次查看时替换单例页签范围，普通切换不覆盖用户已调整的条件。
    if (result === 'activated') store.replaceContentTab(appNumber, tab.key, tab);
  };
}
