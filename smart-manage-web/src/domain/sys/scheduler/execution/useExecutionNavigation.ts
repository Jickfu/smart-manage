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
import { executionAccess } from './permissions';

const componentKey = componentKeys.schedulerExecution;

/** 只从工作台已加载的授权菜单跳转，任务列表权限不能代替执行记录权限。 */
export function useExecutionNavigation(appNumber: string, active: boolean) {
  const menus = useQuery({
    queryKey: menuQueryKeys.userByApp(appNumber),
    queryFn: () => getUserMenusByAppNumber(appNumber),
    enabled: false,
  });
  const entry =
    active && menus.isSuccess ? findMenuEntry(menus.data.routes ?? [], 'execution') : null;
  const available =
    entry?.targetType === 'INTERNAL_PAGE' && entry.component?.trim() === componentKey;
  const { can } = usePermissionAccess(available ? executionAccess.prefix : undefined);
  if (!available || !can(executionAccess.permissions.list)) return undefined;

  return (jobId: string) => {
    const store = useWorkbenchStore.getState();
    const tab = {
      key: createListTabKey(componentKey),
      componentKey,
      pageType: 'LIST' as const,
      closable: true,
      context: { jobId, revision: generateUUID() },
    };
    const result = store.addContentTab(appNumber, {
      ...tab,
      label: getRegisteredTabTitle(componentKey, tab.pageType),
    });
    // 已打开的单例只会被激活。显式跳转才替换上下文，普通切换保留筛选。
    if (result === 'activated') store.replaceContentTab(appNumber, tab.key, tab);
  };
}
