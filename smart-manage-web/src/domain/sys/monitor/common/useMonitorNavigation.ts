import { useQuery } from '@tanstack/react-query';
import { createListTabKey } from '@/domain/common/page/tab/tabKeys';
import { getRegisteredTabTitle } from '@/domain/common/registry/componentRegistry';
import { findMenuEntry } from '@/pages/workbench/menuNavigation';
import { useWorkbenchStore } from '@/stores/workbench';
import { generateUUID } from '@/utils';
import { getUserMenusByAppNumber } from '../../base/menu/api';
import { menuQueryKeys } from '../../base/menu/queryKeys';

/** 只使用当前应用已有的可见内部菜单。复用已打开的页签时也必须替换定位条件。 */
export function useMonitorNavigation(appNumber: string) {
  const menus = useQuery({
    queryKey: menuQueryKeys.userByApp(appNumber),
    queryFn: () => getUserMenusByAppNumber(appNumber),
    enabled: false,
  });
  return (number: string, componentKey: string, pageType: 'CUSTOM' | 'LIST' = 'CUSTOM') => {
    const entry = menus.isSuccess ? findMenuEntry(menus.data.routes ?? [], number) : null;
    if (entry?.targetType !== 'INTERNAL_PAGE' || entry.component?.trim() !== componentKey)
      return undefined;
    return (context: Record<string, string>) => {
      const store = useWorkbenchStore.getState();
      const tab = {
        key: createListTabKey(componentKey),
        componentKey,
        pageType,
        closable: true,
        context: { ...context, revision: generateUUID() },
      };
      const result = store.addContentTab(appNumber, {
        ...tab,
        label: getRegisteredTabTitle(componentKey, pageType),
      });
      if (result === 'activated') store.replaceContentTab(appNumber, tab.key, tab);
      return result !== 'capacity-exceeded';
    };
  };
}
