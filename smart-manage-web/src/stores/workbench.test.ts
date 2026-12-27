import { beforeEach, describe, expect, it, vi } from 'vitest';
import { OperationType } from '@/domain/common/page/types';
import { createBillTabKey, createExternalLinkTabKey } from '@/domain/common/page/tab/tabKeys';
import { createEditTabLifecycle } from '@/domain/common/page/edit/useEditTabLifecycle';
import { componentRegistry } from '@/domain/common/registry/componentRegistry';
import type { AppVO } from '@/domain/sys/base/app/types';
import { useWorkbenchStore } from './workbench';
import { RETAINED_PAGE_LIMIT, RETAINED_PAGE_WARNING_THRESHOLD } from './workbench';
import { isContentPageActive } from '@/pages/workbench/pageActivity';

const APP_NUMBER = 'demo';
const COMPONENT_KEY = 'demo/procurement/purchase-requisition/edit';

const appInfo: AppVO = {
  id: '1',
  domainNumber: 'demo',
  number: APP_NUMBER,
  name: '采购管理',
  icon: 'app',
  iconColor: '#165dff',
  seq: 1,
  description: '',
};

describe('workbench store', () => {
  beforeEach(() => {
    componentRegistry[COMPONENT_KEY] = {
      featureKey: 'demo/procurement/purchase-requisition',
      title: '采购申请',
      pageType: 'EDIT',
      component: () => null,
    };
    componentRegistry['sys/base/ui-config'] = {
      featureKey: 'sys/base/ui-config',
      title: '界面配置',
      pageType: 'CUSTOM',
      component: () => null,
    };
    useWorkbenchStore.setState({
      workspaces: {},
      beforeCloseCallbacks: {},
      failedCloseCallbacks: {},
      capacityNotice: undefined,
    });
    useWorkbenchStore.getState().initWorkspace(APP_NUMBER, appInfo);
  });

  it('保存新增单据后将临时页签替换为真实单据页签', () => {
    const store = useWorkbenchStore.getState();
    expect(store.openAddNewTab(APP_NUMBER, COMPONENT_KEY)).toBe('opened');
    const temporaryTab = useWorkbenchStore
      .getState()
      .workspaces[APP_NUMBER]!.contentTabs.find((tab) => tab.temporary);
    expect(temporaryTab).toBeDefined();

    const billId = '1987654321098765432';
    const realTabKey = createBillTabKey(COMPONENT_KEY, billId);
    const lifecycle = createEditTabLifecycle({
      appNumber: APP_NUMBER,
      tabKey: temporaryTab!.key,
      componentKey: COMPONENT_KEY,
      operationType: OperationType.ADDNEW,
    });
    lifecycle.promoteToPersistedTab(billId);

    const workspace = useWorkbenchStore.getState().workspaces[APP_NUMBER]!;
    expect(workspace.activeContentTabKey).toBe(realTabKey);
    expect(workspace.contentTabs.some((tab) => tab.key === temporaryTab!.key)).toBe(false);
    expect(workspace.contentTabs.find((tab) => tab.key === realTabKey)?.billId).toBe(billId);
  });

  it('页签晋升迁移关闭守卫，并在保存期间切换页签后激活真实单据', () => {
    const store = useWorkbenchStore.getState();
    store.openAddNewTab(APP_NUMBER, COMPONENT_KEY);
    const temporaryTab = useWorkbenchStore
      .getState()
      .workspaces[APP_NUMBER]!.contentTabs.find((tab) => tab.temporary)!;
    const guard = vi.fn().mockResolvedValue(false);
    store.registerBeforeClose(APP_NUMBER, temporaryTab.key, guard);
    store.activateContentTab(APP_NUMBER, '__home__');

    createEditTabLifecycle({
      appNumber: APP_NUMBER,
      tabKey: temporaryTab.key,
      componentKey: COMPONENT_KEY,
      operationType: OperationType.ADDNEW,
    }).promoteToPersistedTab('new-id');

    const realTabKey = createBillTabKey(COMPONENT_KEY, 'new-id');
    const state = useWorkbenchStore.getState();
    expect(state.workspaces[APP_NUMBER]!.activeContentTabKey).toBe(realTabKey);
    expect(state.beforeCloseCallbacks[`${APP_NUMBER}:${temporaryTab.key}`]).toBeUndefined();
    expect(state.beforeCloseCallbacks[`${APP_NUMBER}:${realTabKey}`]).toBe(guard);
  });

  it('编辑模式不晋升页签，退出仍经过当前页签关闭守卫', async () => {
    const store = useWorkbenchStore.getState();
    store.openBillTab(APP_NUMBER, COMPONENT_KEY, 'persisted', OperationType.EDIT);
    const tabKey = createBillTabKey(COMPONENT_KEY, 'persisted');
    const guard = vi.fn().mockResolvedValue(false);
    store.registerBeforeClose(APP_NUMBER, tabKey, guard);
    const lifecycle = createEditTabLifecycle({
      appNumber: APP_NUMBER,
      tabKey,
      componentKey: COMPONENT_KEY,
      operationType: OperationType.EDIT,
    });
    const previousWorkspace = useWorkbenchStore.getState().workspaces[APP_NUMBER];

    lifecycle.promoteToPersistedTab('different-id');
    expect(lifecycle.isAddNew).toBe(false);
    expect(useWorkbenchStore.getState().workspaces[APP_NUMBER]).toBe(previousWorkspace);
    await lifecycle.exit();
    expect(guard).toHaveBeenCalledOnce();
    expect(
      useWorkbenchStore
        .getState()
        .workspaces[APP_NUMBER]!.contentTabs.some((tab) => tab.key === tabKey),
    ).toBe(true);
  });

  it('保存期间新增页签已关闭时拒绝晋升，不产生悬空激活键', async () => {
    const store = useWorkbenchStore.getState();
    store.openAddNewTab(APP_NUMBER, COMPONENT_KEY);
    const temporaryTab = useWorkbenchStore
      .getState()
      .workspaces[APP_NUMBER]!.contentTabs.find((tab) => tab.temporary)!;
    const lifecycle = createEditTabLifecycle({
      appNumber: APP_NUMBER,
      tabKey: temporaryTab.key,
      componentKey: COMPONENT_KEY,
      operationType: OperationType.ADDNEW,
    });
    await lifecycle.exit();
    const previousWorkspace = useWorkbenchStore.getState().workspaces[APP_NUMBER]!;
    expect(() => lifecycle.promoteToPersistedTab('saved-after-close')).toThrow('已关闭');
    const workspace = useWorkbenchStore.getState().workspaces[APP_NUMBER]!;
    expect(workspace).toBe(previousWorkspace);
    expect(workspace.contentTabs.some((tab) => tab.key === workspace.activeContentTabKey)).toBe(
      true,
    );
    expect(workspace.contentTabs.some((tab) => tab.billId === 'saved-after-close')).toBe(false);
    await store.closeWorkspace(APP_NUMBER);
    expect(() => lifecycle.promoteToPersistedTab('saved-after-close')).toThrow('已关闭');
    expect(useWorkbenchStore.getState().workspaces[APP_NUMBER]).toBeUndefined();
  });

  it('新增页签保留调用页面传入的初始化上下文', () => {
    const store = useWorkbenchStore.getState();

    store.openAddNewTab(APP_NUMBER, COMPONENT_KEY, { categoryId: '1001' });

    const temporaryTab = useWorkbenchStore
      .getState()
      .workspaces[APP_NUMBER]!.contentTabs.find((tab) => tab.temporary);
    expect(temporaryTab?.context).toEqual({ categoryId: '1001' });
  });

  it('关闭存在脏数据的页签时尊重关闭保护结果', async () => {
    const store = useWorkbenchStore.getState();
    store.openBillTab(APP_NUMBER, COMPONENT_KEY, '100', OperationType.EDIT);
    const tabKey = createBillTabKey(COMPONENT_KEY, '100');
    const guard = vi.fn().mockResolvedValue(false);
    store.registerBeforeClose(APP_NUMBER, tabKey, guard);

    await store.removeContentTab(APP_NUMBER, tabKey);

    expect(guard).toHaveBeenCalledOnce();
    expect(
      useWorkbenchStore
        .getState()
        .workspaces[APP_NUMBER]!.contentTabs.some((tab) => tab.key === tabKey),
    ).toBe(true);
  });

  it('成功关闭页签后同时释放关闭回调', async () => {
    const store = useWorkbenchStore.getState();
    store.openBillTab(APP_NUMBER, COMPONENT_KEY, '101', OperationType.EDIT);
    const tabKey = createBillTabKey(COMPONENT_KEY, '101');
    const guard = vi.fn().mockResolvedValue(true);
    store.registerBeforeClose(APP_NUMBER, tabKey, guard);

    await store.removeContentTab(APP_NUMBER, tabKey);

    const state = useWorkbenchStore.getState();
    expect(guard).toHaveBeenCalledOnce();
    expect(state.workspaces[APP_NUMBER]!.contentTabs.some((tab) => tab.key === tabKey)).toBe(false);
    expect(state.beforeCloseCallbacks[`${APP_NUMBER}:${tabKey}`]).toBeUndefined();
  });

  it('单页签关闭等待期间保留其他页签最新注册的关闭守卫', async () => {
    const store = useWorkbenchStore.getState();
    store.openBillTab(APP_NUMBER, COMPONENT_KEY, '101-a', OperationType.EDIT);
    store.openBillTab(APP_NUMBER, COMPONENT_KEY, '101-b', OperationType.EDIT);
    const closingTabKey = createBillTabKey(COMPONENT_KEY, '101-a');
    const otherTabKey = createBillTabKey(COMPONENT_KEY, '101-b');
    let allowClose: (() => void) | undefined;
    const waitingGuard = vi.fn(
      () =>
        new Promise<boolean>((resolve) => {
          allowClose = () => resolve(true);
        }),
    );
    const latestOtherGuard = vi.fn().mockResolvedValue(false);
    store.registerBeforeClose(APP_NUMBER, closingTabKey, waitingGuard);

    const closing = store.removeContentTab(APP_NUMBER, closingTabKey);
    await vi.waitFor(() => expect(waitingGuard).toHaveBeenCalledOnce());
    store.registerBeforeClose(APP_NUMBER, otherTabKey, latestOtherGuard);
    allowClose?.();
    await closing;

    const state = useWorkbenchStore.getState();
    expect(state.beforeCloseCallbacks[`${APP_NUMBER}:${otherTabKey}`]).toBe(latestOtherGuard);
    expect(state.beforeCloseCallbacks[`${APP_NUMBER}:${closingTabKey}`]).toBeUndefined();
  });

  it('单页签关闭等待期间不会复活其他页签已注销的关闭守卫', async () => {
    const store = useWorkbenchStore.getState();
    store.openBillTab(APP_NUMBER, COMPONENT_KEY, '101-c', OperationType.EDIT);
    store.openBillTab(APP_NUMBER, COMPONENT_KEY, '101-d', OperationType.EDIT);
    const closingTabKey = createBillTabKey(COMPONENT_KEY, '101-c');
    const otherTabKey = createBillTabKey(COMPONENT_KEY, '101-d');
    let allowClose: (() => void) | undefined;
    store.registerBeforeClose(
      APP_NUMBER,
      closingTabKey,
      vi.fn(
        () =>
          new Promise<boolean>((resolve) => {
            allowClose = () => resolve(true);
          }),
      ),
    );
    store.registerBeforeClose(APP_NUMBER, otherTabKey, vi.fn().mockResolvedValue(true));

    const closing = store.removeContentTab(APP_NUMBER, closingTabKey);
    await vi.waitFor(() => expect(allowClose).toBeTypeOf('function'));
    store.unregisterBeforeClose(APP_NUMBER, otherTabKey);
    allowClose?.();
    await closing;

    expect(
      useWorkbenchStore.getState().beforeCloseCallbacks[`${APP_NUMBER}:${otherTabKey}`],
    ).toBeUndefined();
  });

  it('页面有效激活状态同时受顶部应用和内容页签控制', () => {
    expect(isContentPageActive(true, true)).toBe(true);
    expect(isContentPageActive(false, true)).toBe(false);
    expect(isContentPageActive(true, false)).toBe(false);
  });

  it('全局关闭检查尊重页面拒绝结果且不继续检查后续页面', async () => {
    const store = useWorkbenchStore.getState();
    store.openBillTab(APP_NUMBER, COMPONENT_KEY, '110', OperationType.EDIT);
    store.openBillTab(APP_NUMBER, COMPONENT_KEY, '111', OperationType.EDIT);
    const firstGuard = vi.fn().mockResolvedValue(false);
    const secondGuard = vi.fn().mockResolvedValue(true);
    store.registerBeforeClose(APP_NUMBER, createBillTabKey(COMPONENT_KEY, '110'), firstGuard);
    store.registerBeforeClose(APP_NUMBER, createBillTabKey(COMPONENT_KEY, '111'), secondGuard);

    expect(await store.checkAllDirty()).toBe(false);
    expect(firstGuard).toHaveBeenCalledOnce();
    expect(secondGuard).not.toHaveBeenCalled();
  });

  it('关闭时先检查正常页面守卫，再确认故障页的未知状态', async () => {
    const store = useWorkbenchStore.getState();
    store.openBillTab(APP_NUMBER, COMPONENT_KEY, 'failed', OperationType.EDIT);
    const tabKey = createBillTabKey(COMPONENT_KEY, 'failed');
    const calls: string[] = [];
    store.registerBeforeClose(APP_NUMBER, tabKey, async () => {
      calls.push('normal');
      return true;
    });
    store.registerFailedClose(APP_NUMBER, tabKey, async () => {
      calls.push('failed');
      return false;
    });

    expect(await store.closeContentTabs(APP_NUMBER, [tabKey])).toBe(false);
    expect(calls).toEqual(['normal', 'failed']);
    expect(
      useWorkbenchStore
        .getState()
        .workspaces[APP_NUMBER]!.contentTabs.some((tab) => tab.key === tabKey),
    ).toBe(true);
  });

  it('全局关闭先检查所有工作区的正常守卫，再确认任一故障页', async () => {
    const store = useWorkbenchStore.getState();
    const otherAppNumber = 'other';
    store.initWorkspace(otherAppNumber, { ...appInfo, id: '2', number: otherAppNumber });
    store.openBillTab(otherAppNumber, COMPONENT_KEY, 'normal', OperationType.EDIT);
    const calls: string[] = [];
    store.registerFailedClose(APP_NUMBER, '__home__', async () => {
      calls.push('failed');
      return true;
    });
    store.registerBeforeClose(
      otherAppNumber,
      createBillTabKey(COMPONENT_KEY, 'normal'),
      async () => {
        calls.push('normal');
        return true;
      },
    );

    expect(await store.checkAllDirty()).toBe(true);
    expect(calls).toEqual(['normal', 'failed']);
  });

  it('整页刷新预检只运行正常守卫，故障风险由刷新入口最终统一确认', async () => {
    const store = useWorkbenchStore.getState();
    const normalGuard = vi.fn().mockResolvedValue(true);
    const failedGuard = vi.fn().mockResolvedValue(true);
    store.openBillTab(APP_NUMBER, COMPONENT_KEY, 'reload', OperationType.EDIT);
    const tabKey = createBillTabKey(COMPONENT_KEY, 'reload');
    store.registerBeforeClose(APP_NUMBER, tabKey, normalGuard);
    store.registerFailedClose(APP_NUMBER, tabKey, failedGuard);

    expect(await store.checkAllBeforeClose()).toBe(true);
    expect(normalGuard).toHaveBeenCalledOnce();
    expect(failedGuard).not.toHaveBeenCalled();
  });

  it('关闭整个应用时包含不可单独关闭的故障首页确认', async () => {
    const store = useWorkbenchStore.getState();
    const failedHomeGuard = vi.fn().mockResolvedValue(false);
    store.registerFailedClose(APP_NUMBER, '__home__', failedHomeGuard);

    expect(await store.closeWorkspace(APP_NUMBER)).toBe(false);
    expect(failedHomeGuard).toHaveBeenCalledOnce();
    expect(useWorkbenchStore.getState().workspaces[APP_NUMBER]).toBeDefined();
  });

  it('关闭工作区时会检查守卫等待期间新增的页签', async () => {
    const store = useWorkbenchStore.getState();
    const firstTabKey = createBillTabKey(COMPONENT_KEY, '120');
    const addedTabKey = createBillTabKey(COMPONENT_KEY, '121');
    const addedGuard = vi.fn().mockResolvedValue(true);
    store.openBillTab(APP_NUMBER, COMPONENT_KEY, '120', OperationType.EDIT);
    store.registerBeforeClose(
      APP_NUMBER,
      firstTabKey,
      vi.fn().mockImplementation(async () => {
        store.openBillTab(APP_NUMBER, COMPONENT_KEY, '121', OperationType.EDIT);
        store.registerBeforeClose(APP_NUMBER, addedTabKey, addedGuard);
        return true;
      }),
    );

    expect(await store.closeWorkspace(APP_NUMBER)).toBe(true);
    expect(addedGuard).toHaveBeenCalledOnce();
    expect(useWorkbenchStore.getState().workspaces[APP_NUMBER]).toBeUndefined();
  });

  it('销毁工作区时释放该应用的全部关闭回调', () => {
    const store = useWorkbenchStore.getState();
    store.openBillTab(APP_NUMBER, COMPONENT_KEY, '102', OperationType.EDIT);
    const tabKey = createBillTabKey(COMPONENT_KEY, '102');
    store.registerBeforeClose(APP_NUMBER, tabKey, vi.fn().mockResolvedValue(true));

    store.destroyWorkspace(APP_NUMBER);

    const state = useWorkbenchStore.getState();
    expect(state.workspaces[APP_NUMBER]).toBeUndefined();
    expect(state.beforeCloseCallbacks[`${APP_NUMBER}:${tabKey}`]).toBeUndefined();
  });

  it('跨应用累计保活页面并在 40 个时提醒、超过 50 个时拒绝新增', () => {
    const store = useWorkbenchStore.getState();
    const otherAppNumber = 'other';
    store.initWorkspace(otherAppNumber, { ...appInfo, id: '2', number: otherAppNumber });
    for (let index = 0; index < RETAINED_PAGE_WARNING_THRESHOLD - 2; index += 1) {
      expect(store.openBillTab(APP_NUMBER, COMPONENT_KEY, String(index), OperationType.VIEW)).toBe(
        'opened',
      );
    }
    expect(useWorkbenchStore.getState().capacityNotice).toMatchObject({
      type: 'warning',
      retainedPageCount: RETAINED_PAGE_WARNING_THRESHOLD,
    });

    for (
      let index = RETAINED_PAGE_WARNING_THRESHOLD - 2;
      index < RETAINED_PAGE_LIMIT - 2;
      index += 1
    ) {
      expect(store.openBillTab(APP_NUMBER, COMPONENT_KEY, String(index), OperationType.VIEW)).toBe(
        'opened',
      );
    }
    const activeBeforeRejection =
      useWorkbenchStore.getState().workspaces[APP_NUMBER]!.activeContentTabKey;
    expect(store.openBillTab(APP_NUMBER, COMPONENT_KEY, 'rejected', OperationType.VIEW)).toBe(
      'capacity-exceeded',
    );
    const state = useWorkbenchStore.getState();
    expect(
      Object.values(state.workspaces).reduce(
        (count, workspace) => count + workspace.contentTabs.length,
        0,
      ),
    ).toBe(RETAINED_PAGE_LIMIT);
    expect(state.workspaces[APP_NUMBER]!.activeContentTabKey).toBe(activeBeforeRejection);
    expect(state.capacityNotice).toMatchObject({
      type: 'limit',
      retainedPageCount: RETAINED_PAGE_LIMIT,
    });
  });

  it('容量通知按修订号消费，旧消费动作不会清除更新事件', () => {
    const store = useWorkbenchStore.getState();
    for (let index = 0; index < RETAINED_PAGE_LIMIT - 1; index += 1) {
      store.openBillTab(APP_NUMBER, COMPONENT_KEY, String(index), OperationType.VIEW);
    }
    const warningRevision = useWorkbenchStore.getState().capacityNotice!.revision;
    store.openBillTab(APP_NUMBER, COMPONENT_KEY, 'rejected', OperationType.VIEW);
    const limitRevision = useWorkbenchStore.getState().capacityNotice!.revision;

    store.consumeCapacityNotice(warningRevision);
    expect(useWorkbenchStore.getState().capacityNotice?.revision).toBe(limitRevision);
    store.consumeCapacityNotice(limitRevision);
    expect(useWorkbenchStore.getState().capacityNotice).toBeUndefined();
  });

  it('显式定位一次更新激活状态和上下文，普通激活保留筛选及自定义标题', () => {
    const store = useWorkbenchStore.getState();
    const tab = { key: 'list:target', label: '列表', closable: true, context: { id: '1' } };
    store.addContentTab(APP_NUMBER, tab);
    store.updateContentTabLabel(APP_NUMBER, tab.key, '当前列表');
    store.addContentTab(APP_NUMBER, { key: 'other', label: '其他', closable: true });
    const updates: string[] = [];
    const unsubscribe = useWorkbenchStore.subscribe(({ workspaces }) => {
      const workspace = workspaces[APP_NUMBER]!;
      if (workspace.activeContentTabKey === tab.key)
        updates.push(workspace.contentTabs.find((item) => item.key === tab.key)!.context!.id!);
    });
    try {
      store.addContentTab(APP_NUMBER, { ...tab, context: { id: '2' } }, 'locate');
      expect(updates).toEqual(['2']);
      store.addContentTab(APP_NUMBER, tab);
      expect(updates).toEqual(['2', '2']);
    } finally {
      unsubscribe();
    }
    expect(
      useWorkbenchStore
        .getState()
        .workspaces[APP_NUMBER]!.contentTabs.find((item) => item.key === tab.key)?.label,
    ).toBe('当前列表');
  });

  it('达到上限后仍可激活已有页签且临时页签晋升不重复占用容量', () => {
    const store = useWorkbenchStore.getState();
    store.openAddNewTab(APP_NUMBER, COMPONENT_KEY);
    const temporaryTab = useWorkbenchStore
      .getState()
      .workspaces[APP_NUMBER]!.contentTabs.find((tab) => tab.temporary)!;
    for (let index = 0; index < RETAINED_PAGE_LIMIT - 2; index += 1) {
      store.openBillTab(APP_NUMBER, COMPONENT_KEY, String(index), OperationType.VIEW);
    }

    expect(store.openAddNewTab(APP_NUMBER, COMPONENT_KEY)).toBe('capacity-exceeded');
    expect(store.addContentTab(APP_NUMBER, temporaryTab)).toBe('activated');
    store.replaceContentTab(APP_NUMBER, temporaryTab.key, {
      key: createBillTabKey(COMPONENT_KEY, 'promoted'),
      closable: true,
      componentKey: COMPONENT_KEY,
      pageType: 'EDIT',
      operationType: OperationType.EDIT,
      billId: 'promoted',
    });
    expect(useWorkbenchStore.getState().workspaces[APP_NUMBER]!.contentTabs).toHaveLength(
      RETAINED_PAGE_LIMIT,
    );
  });

  it('自定义配置页按 CUSTOM 协议打开且保持单实例', () => {
    const store = useWorkbenchStore.getState();
    const componentKey = 'sys/base/ui-config';

    expect(store.openCustomTab(APP_NUMBER, componentKey)).toBe('opened');
    expect(store.openCustomTab(APP_NUMBER, componentKey)).toBe('activated');

    const tabs = useWorkbenchStore
      .getState()
      .workspaces[APP_NUMBER]!.contentTabs.filter((tab) => tab.componentKey === componentKey);
    expect(tabs).toHaveLength(1);
    expect(tabs[0]?.pageType).toBe('CUSTOM');
  });

  it('iframe 外链按菜单身份打开且保持单实例', () => {
    const store = useWorkbenchStore.getState();

    expect(store.openExternalLinkTab(APP_NUMBER, 'menu-1', '外部首页', 'https://x.com/home')).toBe(
      'opened',
    );
    expect(store.openExternalLinkTab(APP_NUMBER, 'menu-1', '外部首页', 'https://x.com/home')).toBe(
      'activated',
    );

    const tabKey = createExternalLinkTabKey('menu-1');
    const tabs = useWorkbenchStore
      .getState()
      .workspaces[APP_NUMBER]!.contentTabs.filter((tab) => tab.key === tabKey);
    expect(tabs).toHaveLength(1);
    expect(tabs[0]?.label).toBe('外部首页');
    expect(tabs[0]?.externalUrl).toBe('https://x.com/home');
  });

  it('页面可以强制覆盖页签标题且不改变页签身份', () => {
    const store = useWorkbenchStore.getState();
    store.openBillTab(APP_NUMBER, COMPONENT_KEY, '200', OperationType.EDIT);
    const tabKey = createBillTabKey(COMPONENT_KEY, '200');

    store.updateContentTabLabel(APP_NUMBER, tabKey, '采购申请 · PR-200');

    const tab = useWorkbenchStore
      .getState()
      .workspaces[APP_NUMBER]!.contentTabs.find((item) => item.key === tabKey);
    expect(tab?.label).toBe('采购申请 · PR-200');
    expect(tab?.key).toBe(tabKey);
    expect(tab?.billId).toBe('200');
  });
});
