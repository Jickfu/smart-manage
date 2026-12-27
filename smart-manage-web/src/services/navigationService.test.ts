import { beforeEach, describe, expect, it, vi } from 'vitest';
import { appInfo, editComponentKey, resetWorkbench } from '@/test/workbenchFixture';
import type { AppVO } from '@/domain/sys/base/app/types';
import { componentRegistry } from '@/domain/common/registry/componentRegistry';
import { OperationType } from '@/domain/common/page/types';
import { useHeaderTabsStore } from '@/stores/headerTabs';
import { RETAINED_PAGE_LIMIT, useWorkbenchStore } from '@/stores/workbench';
import type { MenuVO } from '@/types/api';
import passwordPages from '@/domain/sys/base/passwordConfig/pageRegistration';
import { openApp, openMenuItem } from './navigationService';

const { openByNumber } = vi.hoisted(() => ({
  openByNumber: vi.fn<(appNumber: string) => Promise<AppVO>>(),
}));

vi.mock('@/domain/sys/base/app/api', () => ({
  openByNumber: (appNumber: string) => openByNumber(appNumber),
}));

const componentKey = 'sys/base/user';
const menuItem: MenuVO = {
  id: 'menu-user',
  number: 'user',
  name: '用户管理',
  icon: '',
  level: 1,
  routes: [],
  component: componentKey,
  targetType: 'INTERNAL_PAGE',
};

describe('navigationService', () => {
  beforeEach(() => {
    openByNumber.mockReset();
    componentRegistry[componentKey] = {
      featureKey: componentKey,
      title: '用户管理',
      pageType: 'LIST',
      component: () => null,
    };
    resetWorkbench();
    useHeaderTabsStore.setState({
      tabs: [
        { key: 'home', label: '首页', type: 'system', pinned: false, loaded: true },
        { key: 'apps', label: '应用', type: 'system', pinned: false, loaded: true },
      ],
      activeKey: 'home',
      activeHistory: ['home'],
    });
  });

  it('快速发起单例编辑页，重复点击复用页签，拒绝需要单据 ID 的编辑页', async () => {
    const password = passwordPages[0]!;
    componentRegistry[password.componentKey] = password;
    openByNumber.mockResolvedValue(appInfo('base'));
    const target = { ...menuItem, component: password.componentKey };
    await openMenuItem('base', target);
    await openMenuItem('base', target);
    const tabs = useWorkbenchStore.getState().workspaces.base!.contentTabs;
    expect(tabs).toHaveLength(2);
    expect(tabs[1]).toMatchObject({
      label: '密码策略',
      pageType: 'EDIT',
      operationType: OperationType.EDIT,
    });
    await expect(
      openMenuItem('base', { ...menuItem, component: editComponentKey }),
    ).rejects.toThrow('不能作为独立菜单');
    delete componentRegistry[password.componentKey];
  });

  it('外链地址变化不复用已打开的旧页面', async () => {
    openByNumber.mockResolvedValue(appInfo('base'));
    const target: MenuVO = {
      ...menuItem,
      targetType: 'EXTERNAL_LINK',
      externalOpenMode: 'IFRAME',
      externalUrl: 'https://example.com/old',
    };
    await openMenuItem('base', target);
    await expect(
      openMenuItem('base', { ...target, externalUrl: 'https://example.com/new' }),
    ).rejects.toThrow('请关闭');
  });

  it('49 个页面时拒绝需要同时创建应用首页和菜单的组合导航且状态不变', async () => {
    const store = useWorkbenchStore.getState();
    store.initWorkspace('A', appInfo('A'));
    useHeaderTabsStore.getState().addAppTab('A', '应用 A');
    for (let index = 0; index < RETAINED_PAGE_LIMIT - 2; index += 1) {
      store.openBillTab('A', editComponentKey, String(index), OperationType.VIEW);
    }
    const workspacesBefore = useWorkbenchStore.getState().workspaces;
    const headerBefore = useHeaderTabsStore.getState();
    openByNumber.mockResolvedValue(appInfo('B'));

    expect(await openMenuItem('B', menuItem)).toEqual({ status: 'capacity-exceeded' });
    expect(useWorkbenchStore.getState().workspaces).toBe(workspacesBefore);
    expect(useHeaderTabsStore.getState().tabs).toEqual(headerBefore.tabs);
    expect(useHeaderTabsStore.getState().activeKey).toBe('A');
  });

  it('50 个页面时拒绝已加载非当前应用的新菜单且不切换应用', async () => {
    const store = useWorkbenchStore.getState();
    store.initWorkspace('A', appInfo('A'));
    store.initWorkspace('B', appInfo('B'));
    useHeaderTabsStore.getState().addAppTab('B', '应用 B');
    useHeaderTabsStore.getState().addAppTab('A', '应用 A');
    for (let index = 0; index < RETAINED_PAGE_LIMIT - 2; index += 1) {
      store.openBillTab('A', editComponentKey, String(index), OperationType.VIEW);
    }

    expect(await openMenuItem('B', menuItem)).toEqual({ status: 'capacity-exceeded' });
    expect(useHeaderTabsStore.getState().activeKey).toBe('A');
    expect(useWorkbenchStore.getState().workspaces.B?.contentTabs).toHaveLength(1);
  });

  it('异步组合导航被新导航取代后不再创建工作区或页签', async () => {
    let resolveApp: ((value: AppVO) => void) | undefined;
    openByNumber.mockReturnValue(
      new Promise<AppVO>((resolve) => {
        resolveApp = resolve;
      }),
    );

    const oldNavigation = openMenuItem('A', menuItem);
    await openApp('home');
    resolveApp?.(appInfo('A'));

    expect(await oldNavigation).toEqual({ status: 'superseded' });
    expect(useWorkbenchStore.getState().workspaces.A).toBeUndefined();
    expect(useHeaderTabsStore.getState().activeKey).toBe('home');
  });
});
