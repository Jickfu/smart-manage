import { getRegisteredTabTitle } from '@/domain/common/registry/componentRegistry';
import { useWorkbenchStore } from '@/stores/workbench';
import { generateUUID } from '@/utils';

const componentKey = 'sys/base/user/role-assignment';

/** 同一用户共用一份跨组织草稿，只有显式跳转才重新定位组织。 */
export function openUserRoleAssignment(appNumber: string, userId: string, orgId: string) {
  const store = useWorkbenchStore.getState();
  const tab = {
    key: `assignment:${componentKey}:${userId}`,
    componentKey,
    pageType: 'CUSTOM' as const,
    billId: userId,
    closable: true,
    context: { orgId, revision: generateUUID() },
  };
  const result = store.addContentTab(appNumber, {
    ...tab,
    label: getRegisteredTabTitle(componentKey, tab.pageType),
  });
  if (result === 'activated') store.replaceContentTab(appNumber, tab.key, tab);
}
