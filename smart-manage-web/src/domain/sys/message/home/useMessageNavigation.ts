import { useQuery } from '@tanstack/react-query';
import { createListTabKey } from '@/domain/common/page/tab/tabKeys';
import {
  componentRegistry,
  getRegisteredTabTitle,
} from '@/domain/common/registry/componentRegistry';
import { getUserMenusByAppNumber } from '@/domain/sys/base/menu/api';
import { menuQueryKeys } from '@/domain/sys/base/menu/queryKeys';
import { findMenuEntry } from '@/pages/workbench/menuNavigation';
import { useWorkbenchStore } from '@/stores/workbench';
import { generateUUID } from '@/utils';

const targets = {
  email_record: 'sys/message/email-record',
  inbox_broadcast: 'sys/message/inbox-broadcast',
};

// 只通过工作台当前可见的菜单入口定位，已打开的列表也应用新条件。
export function useMessageNavigation() {
  const menus = useQuery({
    queryKey: menuQueryKeys.userByApp('message'),
    queryFn: () => getUserMenusByAppNumber('message'),
    enabled: false,
  });
  return (number: keyof typeof targets) => {
    const entry = menus.isSuccess ? findMenuEntry(menus.data.routes ?? [], number) : null;
    const componentKey = targets[number];
    if (entry?.targetType !== 'INTERNAL_PAGE' || entry.component?.trim() !== componentKey)
      return undefined;
    const pageType = componentRegistry[componentKey]?.pageType;
    if (pageType !== 'LIST' && pageType !== 'CUSTOM') return undefined;
    return (context: Record<string, string>) => {
      const store = useWorkbenchStore.getState();
      const tab = {
        key: createListTabKey(componentKey),
        componentKey,
        pageType,
        closable: true,
        context: { ...context, revision: generateUUID() },
      };
      const result = store.addContentTab('message', {
        ...tab,
        label: getRegisteredTabTitle(componentKey, pageType),
      });
      if (result === 'activated') store.replaceContentTab('message', tab.key, tab);
      return result !== 'capacity-exceeded';
    };
  };
}
