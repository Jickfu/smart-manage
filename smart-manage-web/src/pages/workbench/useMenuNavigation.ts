import { useQuery } from '@tanstack/react-query';
import { createListTabKey } from '@/domain/common/page/tab/tabKeys';
import {
  componentRegistry,
  getRegisteredTabTitle,
} from '@/domain/common/registry/componentRegistry';
import { isMenuEntry } from '@/domain/common/registry/menuEntries';
import { getUserMenusByAppNumber } from '@/domain/sys/base/menu/api';
import { menuQueryKeys } from '@/domain/sys/base/menu/queryKeys';
import { useWorkbenchStore } from '@/stores/workbench';
import { generateUUID } from '@/utils';
import { findMenuEntry } from './menuNavigation';

/** 只订阅工作台已加载的可见菜单，不额外拉取。业务操作权限仍由调用页检查。 */
export function useMenuNavigation(appNumber: string) {
  const menus = useQuery({
    queryKey: menuQueryKeys.userByApp(appNumber),
    queryFn: () => getUserMenusByAppNumber(appNumber),
    enabled: false,
  });

  return (number: string, componentKey: string) => {
    const entry = menus.isSuccess ? findMenuEntry(menus.data.routes ?? [], number) : null;
    if (entry?.targetType !== 'INTERNAL_PAGE' || entry.component?.trim() !== componentKey)
      return undefined;
    const page = componentRegistry[componentKey];
    if (!page || !isMenuEntry(page) || page.pageType === 'EDIT') return undefined;
    const pageType = page.pageType;
    return (context: Record<string, string>) => {
      const result = useWorkbenchStore.getState().addContentTab(
        appNumber,
        {
          key: createListTabKey(componentKey),
          componentKey,
          label: getRegisteredTabTitle(componentKey, pageType),
          pageType,
          closable: true,
          context: { ...context, revision: generateUUID() },
        },
        'locate',
      );
      return result !== 'capacity-exceeded';
    };
  };
}
