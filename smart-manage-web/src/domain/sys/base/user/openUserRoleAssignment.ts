import { getRegisteredTabTitle } from '@/domain/common/registry/componentRegistry';
import { useWorkbenchStore } from '@/stores/workbench';
import { generateUUID } from '@/utils';

const componentKey = 'sys/base/user/role-assignment';

/** 同一用户共用一份跨组织草稿，只有显式跳转才重新定位组织。 */
export function openUserRoleAssignment(appNumber: string, userId: string, orgId: string) {
  const store = useWorkbenchStore.getState();
  store.addContentTab(
    appNumber,
    {
      key: `assignment:${componentKey}:${userId}`,
      componentKey,
      label: getRegisteredTabTitle(componentKey, 'CUSTOM'),
      pageType: 'CUSTOM',
      billId: userId,
      closable: true,
      context: { orgId, revision: generateUUID() },
    },
    'locate',
  );
}
