import { useQuery } from '@tanstack/react-query';
import { createListTabKey } from '@/domain/common/page/tab/tabKeys';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { getRegisteredTabTitle } from '@/domain/common/registry/componentRegistry';
import { findMenuEntry } from '@/pages/workbench/menuNavigation';
import { useWorkbenchStore } from '@/stores/workbench';
import { generateUUID } from '@/utils';
import { getUserMenusByAppNumber } from '../menu/api';
import { menuQueryKeys } from '../menu/queryKeys';
import type { FeatureVO } from './types';

/** 使用情况有独立列表权限。跨页定位还必须有工作台当前应用下的真实入口。 */
export function useFeatureNavigation(appNumber: string, feature: FeatureVO, onClose: () => void) {
  const menus = useQuery({
    queryKey: menuQueryKeys.userByApp(appNumber),
    queryFn: () => getUserMenusByAppNumber(appNumber),
    enabled: false,
  });
  return (target: 'menu' | 'permission') => {
    const entry = menus.isSuccess ? findMenuEntry(menus.data.routes ?? [], target) : null;
    const componentKey = componentKeys[target];
    if (entry?.targetType !== 'INTERNAL_PAGE' || entry.component?.trim() !== componentKey) return;
    return () => {
      const store = useWorkbenchStore.getState();
      const tab = {
        key: createListTabKey(componentKey),
        componentKey,
        pageType: 'LIST' as const,
        closable: true,
        context: { featureId: feature.id, featureName: feature.name, revision: generateUUID() },
      };
      const result = store.addContentTab(appNumber, {
        ...tab,
        label: getRegisteredTabTitle(componentKey, tab.pageType),
      });
      // 普通激活保留筛选，显式定位需要替换旧条件。
      if (result === 'activated') store.replaceContentTab(appNumber, tab.key, tab);
      if (result !== 'capacity-exceeded') onClose();
    };
  };
}
