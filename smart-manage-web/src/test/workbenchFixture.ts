import { componentRegistry } from '@/domain/common/registry/componentRegistry';
import type { AppVO } from '@/domain/sys/base/app/types';
import { useWorkbenchStore } from '@/stores/workbench';

export const editComponentKey = 'sys/base/user/edit';
export const appInfo = (number: string): AppVO => ({
  id: number,
  domainNumber: 'sys',
  number,
  name: `应用 ${number}`,
  icon: 'app',
  iconColor: '#165dff',
  seq: 1,
  description: '',
});

export function resetWorkbench() {
  componentRegistry[editComponentKey] = {
    featureKey: 'sys/base/user',
    title: '用户编辑',
    pageType: 'EDIT',
    component: () => null,
  };
  useWorkbenchStore.setState({
    workspaces: {},
    beforeCloseCallbacks: {},
    failedCloseCallbacks: {},
    capacityNotice: undefined,
  });
}
