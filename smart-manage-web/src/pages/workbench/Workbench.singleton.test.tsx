// @vitest-environment jsdom
import { act, type ReactNode } from 'react';
import { createRoot } from 'react-dom/client';
import { expect, it, vi } from 'vitest';
import type { MenuVO } from '@/types/api';
import { OperationType } from '@/domain/common/page/types';
import { componentRegistry } from '@/domain/common/registry/componentRegistry';
import registrations from '@/domain/sys/base/passwordConfig/pageRegistration';
import { openApp, openMenuItem } from '@/services/navigationService';
import { useHeaderTabsStore } from '@/stores/headerTabs';
import { useWorkbenchStore } from '@/stores/workbench';
import { appInfo } from '@/test/workbenchFixture';
import Workbench from './Workbench';

const feedback = vi.hoisted(() => ({ warning: vi.fn(), info: vi.fn(), fromError: vi.fn() }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => feedback,
}));
const menu = vi.hoisted(() => ({ name: '', fetched: false }));
vi.mock('@tanstack/react-query', () => ({
  useQuery: () => ({
    data: { name: menu.name, routes: [] },
    isSuccess: true,
    isFetchedAfterMount: menu.fetched,
  }),
}));
vi.mock('@/domain/common/component/AppSidebar', () => ({
  default: ({ onItemClick }: { onItemClick: (item: MenuVO) => void }) => (
    <button
      onClick={() =>
        onItemClick({
          id: '560000000000000210',
          name: '密码策略',
          icon: '',
          level: 1,
          routes: [],
          targetType: 'INTERNAL_PAGE',
          component: 'sys/base/password-config',
        })
      }
    >
      密码策略
    </button>
  ),
}));
vi.mock('./ContentTabsBar', () => ({ default: () => null }));
vi.mock('./PageRenderer', () => ({ default: () => null }));
vi.mock('./ApplicationHome', () => ({ default: () => null }));
vi.mock('./ExternalLinkFrame', () => ({ default: () => <input /> }));
vi.mock('./ContentTabErrorBoundary', () => ({
  default: ({ children }: { children: ReactNode }) => children,
}));

it('菜单刷新同步后台工作台名称，保留输入和激活状态，快速发起不回退旧标题', async () => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  const container = document.createElement('div');
  const root = createRoot(container);
  const header = useHeaderTabsStore.getState();
  const workbench = useWorkbenchStore.getState();
  const workspace = () => useWorkbenchStore.getState().workspaces.base!;
  const target: MenuVO = {
    id: 'external',
    name: '登记',
    icon: '',
    level: 1,
    routes: [],
    targetType: 'EXTERNAL_LINK',
    externalOpenMode: 'IFRAME',
    externalUrl: 'https://example.com/form',
  };
  const render = async (name: string, fetched = true) => {
    Object.assign(menu, { name, fetched });
    await act(async () => {
      root.render(
        <Workbench appNumber="base" appActive={false} onInitialEntryConsumed={() => {}} />,
      );
    });
  };
  try {
    workbench.initWorkspace('base', appInfo('base'));
    await openMenuItem('base', target);
    header.setAppPinned('base', true);
    workbench.initWorkspace('monitor', appInfo('monitor'));
    header.addAppTab('monitor', '运维中心');
    const before = useHeaderTabsStore.getState();
    const current = workspace();
    await render('挂载前的旧缓存', false);
    expect(workspace().appInfo.name).toBe('应用 base');
    container.querySelector('input')!.value = '未提交';
    await render('新名称');
    expect(workspace()).toEqual({ ...current, appInfo: { ...current.appInfo, name: '新名称' } });
    expect(useWorkbenchStore.getState().workspaces.monitor?.appInfo).toEqual(appInfo('monitor'));
    expect(useHeaderTabsStore.getState()).toMatchObject({
      activeKey: 'monitor',
      activeHistory: before.activeHistory,
      tabs: before.tabs.map((tab) => (tab.key === 'base' ? { ...tab, label: '新名称' } : tab)),
    });
    await render('');
    expect(await openApp('base')).toEqual({ status: 'activated' });
    await act(async () => {
      await openMenuItem('base', target);
    });
    expect(useHeaderTabsStore.getState().tabs.find((tab) => tab.key === 'base')?.label).toBe(
      '新名称',
    );
    expect(container.querySelector('input')!.value).toBe('未提交');
  } finally {
    await act(async () => root.unmount());
    useHeaderTabsStore.setState(header);
    useWorkbenchStore.setState(workbench);
    Object.assign(menu, { name: '', fetched: false });
    vi.unstubAllGlobals();
  }
});

it('密码策略菜单按真实 EDIT 注册打开，重复点击复用页签并保留关闭守卫', async () => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  const registration = registrations[0]!;
  const previousRegistration = componentRegistry[registration.componentKey];
  componentRegistry[registration.componentKey] = registration;
  useWorkbenchStore.setState({
    workspaces: {},
    beforeCloseCallbacks: {},
    failedCloseCallbacks: {},
    capacityNotice: undefined,
  });
  useWorkbenchStore.getState().initWorkspace('base', {
    id: '31',
    domainNumber: 'sys',
    number: 'base',
    name: '系统管理',
    icon: '',
    iconColor: '',
    seq: 1,
    description: '',
  });
  const container = document.createElement('div');
  const root = createRoot(container);
  try {
    await act(async () => {
      root.render(<Workbench appNumber="base" appActive onInitialEntryConsumed={() => {}} />);
    });
    await act(async () => container.querySelector('button')!.click());
    const workspace = useWorkbenchStore.getState().workspaces.base!;
    const tab = workspace.contentTabs.find(
      (item) => item.componentKey === registration.componentKey,
    )!;
    expect(tab).toMatchObject({
      label: '密码策略',
      pageType: 'EDIT',
      operationType: OperationType.EDIT,
    });
    expect(tab.billId).toBeUndefined();
    expect(tab.temporary).not.toBe(true);
    const guard = vi.fn().mockResolvedValue(false);
    useWorkbenchStore.getState().registerBeforeClose('base', tab.key, guard);
    await act(async () => container.querySelector('button')!.click());
    expect(useWorkbenchStore.getState().workspaces.base!.contentTabs).toHaveLength(
      workspace.contentTabs.length,
    );
    await act(async () => useWorkbenchStore.getState().removeContentTab('base', tab.key));
    expect(guard).toHaveBeenCalledOnce();
    expect(useWorkbenchStore.getState().workspaces.base!.activeContentTabKey).toBe(tab.key);
    expect(feedback.fromError).not.toHaveBeenCalled();
  } finally {
    await act(async () => root.unmount());
    if (previousRegistration) componentRegistry[registration.componentKey] = previousRegistration;
    else delete componentRegistry[registration.componentKey];
    vi.unstubAllGlobals();
  }
});
