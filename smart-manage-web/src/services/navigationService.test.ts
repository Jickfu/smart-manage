import { beforeEach, describe, expect, it, vi } from 'vitest';
import { appInfo, editComponentKey, resetWorkbench } from '@/test/workbenchFixture';
import type { AppVO } from '@/domain/sys/base/app/types';
import { componentRegistry } from '@/domain/common/registry/componentRegistry';
import { OperationType } from '@/domain/common/page/types';
import { useHeaderTabsStore } from '@/stores/headerTabs';
import { RETAINED_PAGE_LIMIT, useWorkbenchStore } from '@/stores/workbench';
import type { MenuVO } from '@/types/api';
import passwordPages from '@/domain/sys/base/passwordConfig/pageRegistration';
import { closeAppAndRemove, openApp, openMenuItem } from './navigationService';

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

function deferAppLoad() {
  let resolveApp!: (value: AppVO) => void;
  let rejectApp!: (error: unknown) => void;
  openByNumber.mockReturnValueOnce(
    new Promise<AppVO>((resolve, reject) => {
      resolveApp = resolve;
      rejectApp = reject;
    }),
  );
  return { resolveApp, rejectApp };
}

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

  it('应用编码与对象属性重名时仍按实际工作区加载、复用和关闭', async () => {
    const appNumber: string = 'constructor';
    const header = useHeaderTabsStore.getState();
    header.initializePinnedApps([{ number: appNumber, name: '建设管理' }]);
    openByNumber.mockResolvedValue(appInfo(appNumber));

    expect(await openApp(appNumber)).toEqual({ status: 'opened' });
    expect(await openApp(appNumber)).toEqual({ status: 'activated' });
    expect(openByNumber).toHaveBeenCalledOnce();
    expect(useWorkbenchStore.getState().workspaces[appNumber]?.contentTabs).toHaveLength(1);
    header.setAppPinned(appNumber, false);
    expect(await closeAppAndRemove(appNumber)).toBe(true);
    expect(Object.hasOwn(useWorkbenchStore.getState().workspaces, appNumber)).toBe(false);

    expect(await openMenuItem(appNumber, menuItem)).toEqual({ status: 'menu-opened' });
    expect(useWorkbenchStore.getState().workspaces[appNumber]?.contentTabs).toHaveLength(2);
    expect(openByNumber).toHaveBeenCalledTimes(2);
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
    const { resolveApp } = deferAppLoad();

    const oldNavigation = openMenuItem('A', menuItem);
    await openApp('home');
    resolveApp(appInfo('A'));

    expect(await oldNavigation).toEqual({ status: 'superseded' });
    expect(useWorkbenchStore.getState().workspaces.A).toBeUndefined();
    expect(useHeaderTabsStore.getState().activeKey).toBe('home');
  });

  it('关闭正在首次加载的应用后，迟到的响应不能重新打开它', async () => {
    const header = useHeaderTabsStore.getState();
    header.initializePinnedApps([{ number: 'base', name: '系统管理' }]);
    const { resolveApp } = deferAppLoad();
    const opening = openApp('base');
    header.setAppPinned('base', false);
    expect(await closeAppAndRemove('base')).toBe(true);
    resolveApp(appInfo('base'));

    expect(await opening).toEqual({ status: 'superseded' });
    expect(useWorkbenchStore.getState().workspaces.base).toBeUndefined();
    expect(useHeaderTabsStore.getState().tabs.some((tab) => tab.key === 'base')).toBe(false);
    expect(useHeaderTabsStore.getState().activeKey).toBe('home');
  });

  it('关闭快捷入口正在加载的目标应用后，迟到的失败不再提示', async () => {
    const header = useHeaderTabsStore.getState();
    header.initializePinnedApps([{ number: 'base', name: '系统管理' }]);
    header.setAppPinned('base', false);
    const { rejectApp } = deferAppLoad();
    const opening = openMenuItem('base', menuItem);
    expect(await closeAppAndRemove('base')).toBe(true);
    rejectApp(new Error('加载失败'));

    expect(await opening).toEqual({ status: 'superseded' });
    expect(useHeaderTabsStore.getState().activeKey).toBe('home');
  });

  it('关闭无关应用和拒绝关闭固定应用不影响待完成的导航', async () => {
    const header = useHeaderTabsStore.getState();
    header.initializePinnedApps([{ number: 'base', name: '系统管理' }]);
    openByNumber.mockResolvedValueOnce(appInfo('other'));
    await openApp('other');
    const { resolveApp } = deferAppLoad();
    const opening = openMenuItem('base', menuItem);
    expect(await closeAppAndRemove('other')).toBe(true);
    expect(await closeAppAndRemove('base')).toBe(false);
    resolveApp(appInfo('base'));

    expect(await opening).toEqual({ status: 'menu-opened' });
    expect(useHeaderTabsStore.getState().activeKey).toBe('base');
    expect(useWorkbenchStore.getState().workspaces.base?.contentTabs).toHaveLength(2);
  });
});
