import { beforeEach, describe, expect, it, vi } from 'vitest';
import { appInfo, editComponentKey, resetWorkbench } from '@/test/workbenchFixture';
import type { AppVO } from '@/domain/sys/base/app/types';
import { getUserMenusByAppNumber } from '@/domain/sys/base/menu/api';
import { componentRegistry, getRegisteredPage } from '@/domain/common/registry/componentRegistry';
import { OperationType } from '@/domain/common/page/types';
import { useHeaderTabsStore } from '@/stores/headerTabs';
import { RETAINED_PAGE_LIMIT, useWorkbenchStore } from '@/stores/workbench';
import type { MenuVO } from '@/types/api';
import passwordPages from '@/domain/sys/base/passwordConfig/pageRegistration';
import {
  closeAppAndRemove,
  openApp,
  openBusinessBill,
  openPublishedReport,
  openDomainMenu,
  openMenuItem,
} from './navigationService';

const { openByNumber } = vi.hoisted(() => ({
  openByNumber: vi.fn<(appNumber: string) => Promise<AppVO>>(),
}));

vi.mock('@/domain/sys/base/menu/api', () => ({ getUserMenusByAppNumber: vi.fn() }));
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
    vi.mocked(getUserMenusByAppNumber).mockReset();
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

  const destination = {
    appNumber: 'base',
    menuNumber: 'user',
    componentKey,
    access: { prefix: 'user', permissions: { list: 'list', detail: 'detail', save: 'save' } },
  };

  it('跨应用定位复用列表并更新筛选，已有编辑页只激活不覆盖操作状态', async () => {
    openByNumber.mockResolvedValue(appInfo('base'));
    vi.mocked(getUserMenusByAppNumber).mockResolvedValue({
      ...menuItem,
      level: 0,
      routes: [menuItem],
    });
    const tabs = () => useWorkbenchStore.getState().workspaces.base!.contentTabs;
    await openDomainMenu(destination, { context: { definitionId: '10' } });
    const first = tabs()[1]!.context;
    expect(first?.definitionId).toBe('10');
    await openDomainMenu(destination, { context: { definitionId: '11' } });
    expect(tabs()[1]!.context?.definitionId).toBe('11');
    expect(tabs()[1]!.context?.revision).not.toEqual(first?.revision);
    await openDomainMenu(destination, { operationType: OperationType.EDIT, billId: '11' });
    await openDomainMenu(destination, { operationType: OperationType.VIEW, billId: '11' });
    expect(tabs()).toHaveLength(3);
    expect(tabs()[2]).toMatchObject({
      pageType: 'EDIT',
      operationType: OperationType.EDIT,
      billId: '11',
      componentKey: editComponentKey,
    });
    const context = { application: 'demo.office', workspaceGroupId: '9007199254740993' };
    await openDomainMenu(destination, { operationType: OperationType.ADDNEW, context });
    expect(tabs()[3]).toMatchObject({
      operationType: OperationType.ADDNEW,
      temporary: true,
      context,
    });
    expect(getUserMenusByAppNumber).toHaveBeenCalledTimes(5);
  });

  it('跨应用与应用内显式定位更新同一编辑页的上下文，普通激活保留原状态', async () => {
    openByNumber.mockResolvedValue(appInfo('base'));
    vi.mocked(getUserMenusByAppNumber).mockResolvedValue({
      ...menuItem,
      level: 0,
      routes: [menuItem],
    });
    const first = { bindingId: 'first', revision: '1' };
    const second = { bindingId: 'second', revision: '2' };
    const request = { operationType: OperationType.EDIT, billId: '11' } as const;
    await openDomainMenu(destination, { ...request, context: first });
    const tabs = () => useWorkbenchStore.getState().workspaces.base!.contentTabs;
    expect(tabs()[1]?.context).toEqual(first);
    await openDomainMenu(destination, {
      ...request,
      operationType: OperationType.VIEW,
      context: second,
    });
    expect(tabs()[1]).toMatchObject({ context: second, operationType: OperationType.EDIT });
    const store = useWorkbenchStore.getState();
    store.openBillTab('base', editComponentKey, '11', OperationType.VIEW, first);
    store.openBillTab('base', editComponentKey, '11', OperationType.VIEW);
    expect(tabs()).toHaveLength(2);
    expect(tabs()[1]).toMatchObject({ context: first, operationType: OperationType.EDIT });
  });

  it('跨应用定位缺少授权、菜单指向不符或编辑页归属不同时拒绝打开', async () => {
    const request = { operationType: OperationType.EDIT, billId: '11' } as const;
    for (const routes of [[], [{ ...menuItem, component: 'sys/base/role' }], [menuItem]]) {
      vi.mocked(getUserMenusByAppNumber).mockResolvedValueOnce({ ...menuItem, level: 0, routes });
      componentRegistry[editComponentKey]!.featureKey = 'sys/base/role';
      expect((await openDomainMenu(destination, request)).status).toBe('failed');
    }
    expect(openByNumber).not.toHaveBeenCalled();
    expect(useWorkbenchStore.getState().workspaces.base).toBeUndefined();
  });

  const shortcut = {
    ...menuItem,
    component: 'demo/office/travel_request',
    name: '自定义菜单',
    id: 'travel',
    number: 'request',
  };
  const published = {
    ...shortcut,
    billObjectKey: 'demo.office.travel_request',
    billName: '出差申请',
    path: '/demo/office/travel_request',
  };
  const bill = { objectKey: published.billObjectKey, id: '901', editable: false };

  it('首页和快速发起均按实时授权的报表发布名称打开同一个自定义页，禁止派生编辑入口', async () => {
    openByNumber.mockResolvedValue({ ...appInfo('office'), domainNumber: 'demo' });
    const menu = { ...shortcut, component: 'demo/office/expense_report', number: 'expense_report' };
    const report = {
      ...menu,
      reportKey: 'demo.office.expense_report',
      reportName: '费用统计',
      path: '/demo/office/expense_report',
    };
    vi.mocked(getUserMenusByAppNumber).mockResolvedValue({
      ...menuItem,
      level: 0,
      routes: [report],
    });
    const period = { startDate: '2026-04-01', endDate: '2026-04-30' };
    expect(await openPublishedReport(report.reportKey, period)).toEqual({ status: 'menu-opened' });
    const initial = useWorkbenchStore.getState().workspaces.office!.contentTabs[1]!.context;
    expect(initial).toMatchObject(period);
    expect(await openMenuItem('office', menu)).toEqual({ status: 'menu-opened' });
    const tabs = useWorkbenchStore.getState().workspaces.office!.contentTabs;
    expect(tabs).toHaveLength(2);
    expect(tabs[1]).toMatchObject({
      pageType: 'CUSTOM',
      label: '费用统计',
      publishedReport: { reportKey: report.reportKey, name: '费用统计' },
    });
    expect(getRegisteredPage(menu.component + '/edit', tabs[1]!.publishedReport)).toBeUndefined();
    expect(getRegisteredPage(menu.component)).toBeUndefined();
    expect(tabs[1]?.context).toEqual(initial);
    const next = { startDate: '2026-05-01', endDate: '2026-05-31' };
    expect(await openPublishedReport(report.reportKey, next)).toEqual({ status: 'menu-opened' });
    const changed = useWorkbenchStore.getState().workspaces.office!.contentTabs;
    expect(changed).toHaveLength(2);
    expect(changed[1]?.context).toMatchObject(next);
    expect(changed[1]?.context?.revision).not.toBe(initial?.revision);
    vi.mocked(getUserMenusByAppNumber).mockResolvedValue({
      ...menuItem,
      level: 0,
      routes: [published],
    });
    expect(await openPublishedReport(report.reportKey, next)).toMatchObject({ status: 'failed' });
  });

  it('跨应用联查只使用授权菜单中的发布身份，直接进入原单详情，重复导航不另开页签', async () => {
    openByNumber.mockResolvedValue({ ...appInfo('office'), domainNumber: 'demo' });
    vi.mocked(getUserMenusByAppNumber).mockResolvedValue({
      ...menuItem,
      level: 0,
      routes: [{ ...menuItem, level: 0, routes: [published] }],
    });
    expect(await openBusinessBill(bill)).toEqual({ status: 'menu-opened' });
    expect(await openBusinessBill(bill)).toEqual({ status: 'menu-opened' });
    expect(getUserMenusByAppNumber).toHaveBeenCalledTimes(2);
    expect(openByNumber).toHaveBeenCalledTimes(1);
    expect(useHeaderTabsStore.getState().activeKey).toBe('office');
    const tabs = useWorkbenchStore.getState().workspaces.office!.contentTabs;
    expect(tabs).toHaveLength(2);
    expect(tabs[1]).toMatchObject({
      componentKey: shortcut.component + '/edit',
      pageType: 'EDIT',
      operationType: OperationType.VIEW,
      billId: '901',
      publishedBill: { objectKey: bill.objectKey, name: '出差申请' },
    });
  });

  it('联查代码单据要求同一功能的列表和编辑注册，不能把普通单例页面当作详情', async () => {
    const key = 'test.office.request';
    const list = { ...menuItem, component: key.replaceAll('.', '/') };
    const edit = list.component + '/edit';
    openByNumber.mockResolvedValue(appInfo('office'));
    vi.mocked(getUserMenusByAppNumber).mockResolvedValue({ ...menuItem, level: 0, routes: [list] });
    const entry = { objectKey: key, id: '150', editable: true };
    componentRegistry[list.component] = {
      ...componentRegistry[componentKey]!,
      featureKey: list.component,
    };
    try {
      componentRegistry[edit] = { ...componentRegistry[componentKey]!, pageType: 'EDIT' };
      expect(await openBusinessBill(entry)).toMatchObject({ status: 'failed' });
      expect(openByNumber).not.toHaveBeenCalled();
      componentRegistry[edit].featureKey = list.component;
      expect(await openBusinessBill(entry)).toMatchObject({ status: 'menu-opened' });
      expect(useWorkbenchStore.getState().workspaces.office!.contentTabs[1]).toMatchObject({
        componentKey: edit,
        pageType: 'EDIT',
        operationType: OperationType.EDIT,
        billId: '150',
        publishedBill: undefined,
      });
    } finally {
      delete componentRegistry[list.component];
      delete componentRegistry[edit];
    }
  });

  it('联查入口撤权或用户已切换应用时不打开目标页签', async () => {
    vi.mocked(getUserMenusByAppNumber).mockResolvedValue({ ...menuItem, level: 0, routes: [] });
    expect(await openBusinessBill(bill)).toMatchObject({ status: 'failed' });
    vi.mocked(getUserMenusByAppNumber).mockResolvedValue({
      ...menuItem,
      level: 0,
      routes: [published],
    });
    const opening = openBusinessBill(bill);
    await openApp('home');
    await expect(opening).resolves.toEqual({ status: 'superseded' });
    expect(openByNumber).not.toHaveBeenCalled();
  });

  it('快速发起根据授权菜单打开已发布单据，不污染静态组件注册表', async () => {
    openByNumber.mockResolvedValue({ ...appInfo('office'), domainNumber: 'demo' });
    vi.mocked(getUserMenusByAppNumber).mockResolvedValue({
      ...menuItem,
      level: 0,
      routes: [published],
    });
    await expect(openMenuItem('office', shortcut)).resolves.toEqual({ status: 'menu-opened' });
    expect(getUserMenusByAppNumber).toHaveBeenCalledWith('office');
    const tab = useWorkbenchStore.getState().workspaces.office!.contentTabs[1]!;
    expect(tab).toMatchObject({
      label: '出差申请列表',
      componentKey: shortcut.component,
      pageType: 'LIST',
      publishedBill: { objectKey: published.billObjectKey, name: published.billName },
    });
    expect(getRegisteredPage(shortcut.component, tab.publishedBill)?.pageType).toBe('LIST');
    expect(getRegisteredPage(shortcut.component)).toBeUndefined();
    expect(getRegisteredPage('demo/office/other', tab.publishedBill)).toBeUndefined();
    expect(
      getRegisteredPage(componentKey, { objectKey: 'sys.base.user', name: '重名' }),
    ).toBeUndefined();
  });
  it('拒绝未经授权或发布信息和快捷入口不匹配的单据', async () => {
    await expect(openMenuItem('office', { ...published, number: undefined })).rejects.toThrow(
      '缺少菜单编码',
    );
    for (const entry of [
      { ...published, id: 'another' },
      shortcut,
      { ...published, component: 'demo/office/other' },
    ]) {
      vi.mocked(getUserMenusByAppNumber).mockResolvedValue({
        ...menuItem,
        level: 0,
        routes: [entry],
      });
      await expect(openMenuItem('office', published)).rejects.toThrow('单据入口已变更');
    }
    expect(openByNumber).not.toHaveBeenCalled();
    expect(useWorkbenchStore.getState().workspaces.office).toBeUndefined();
  });
  it('快速发起查询单据授权期间切换应用后忽略迟到失败', async () => {
    vi.mocked(getUserMenusByAppNumber).mockRejectedValueOnce(new Error('迟到的失败'));
    const opening = openMenuItem('office', shortcut);
    await openApp('home');
    await expect(opening).resolves.toEqual({ status: 'superseded' });
    expect(openByNumber).not.toHaveBeenCalled();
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
