/**
 * 导航服务 — 应用切换的唯一入口，统一控制 Store 操作。
 *
 * 架构约定：
 * - Store（headerTabs/workbench）只做纯状态变更
 * - navigationService 是唯一的应用打开/关闭入口
 * - URL 固定不变，应用状态由 Zustand 内存管理
 */

import { useHeaderTabsStore } from '@/stores/headerTabs';
import { getWorkspace, useWorkbenchStore } from '@/stores/workbench';
import { openByNumber } from '@/domain/sys/base/app/api';
import { getMenuPageType } from '@/domain/common/registry/menuEntries';
import { createAccessDeniedError } from '@/domain/common/page/access/access';
import { OperationType } from '@/domain/common/page/types';
import {
  componentRegistry,
  getRegisteredPage,
  getRegisteredTabTitle,
} from '@/domain/common/registry/componentRegistry';
import { getUserMenusByAppNumber } from '@/domain/sys/base/menu/api';
import {
  createAddNewTabKey,
  createBillTabKey,
  createExternalLinkTabKey,
  createListTabKey,
} from '@/domain/common/page/tab/tabKeys';
import { generateUUID } from '@/utils';
import type { DomainMenu } from '@/domain/common/registry/domainExtensions';
import type { MenuVO } from '@/types/api';
import { findMenuEntry, resolveMenuAction } from './menuNavigation';
import type { MenuAction } from './menuNavigation';
import type { ContentTabItem } from '@/stores/workbench';

/** 按对象身份区分同一应用的多次导航，关闭标签时只撤销指向该应用的请求。 */
let latestNavigation: { appNumber: string } | undefined;

function beginNavigation(appNumber: string) {
  latestNavigation = { appNumber };
  return latestNavigation;
}

export type OpenAppResult =
  | { status: 'opened' | 'activated' }
  | { status: 'capacity-exceeded' }
  | { status: 'superseded' }
  | { status: 'failed'; error: unknown };

export type OpenMenuItemResult =
  | OpenAppResult
  | { status: 'menu-opened' }
  | { status: 'external-opened' };

/** 仅同步已有工作台与标题。重新打开会切换当前应用，只改标题则会被快速发起写回旧名称。 */
export function syncOpenedAppName(appNumber: string, name: string) {
  const { workspaces } = useWorkbenchStore.getState();
  const workspace = getWorkspace(workspaces, appNumber);
  const { tabs } = useHeaderTabsStore.getState();
  const target = tabs.find((tab) => tab.type === 'app' && tab.key === appNumber);
  if (!workspace || !target) return;
  if (workspace.appInfo.name !== name) {
    useWorkbenchStore.setState({
      workspaces: {
        ...workspaces,
        [appNumber]: { ...workspace, appInfo: { ...workspace.appInfo, name } },
      },
    });
  }
  if (target.label !== name) {
    useHeaderTabsStore.setState({
      tabs: tabs.map((tab) => (tab === target ? { ...tab, label: name } : tab)),
    });
  }
}

function createMenuTargetTab(action: MenuAction): ContentTabItem | null {
  if (action.type === 'EXTERNAL_NEW_TAB') return null;
  if (action.type === 'EXTERNAL_IFRAME') {
    return {
      key: createExternalLinkTabKey(action.menuId),
      label: action.title,
      closable: true,
      externalUrl: action.externalUrl,
    };
  }
  const published = action.publishedBill ?? action.publishedReport;
  const pageType = getMenuPageType(action.componentKey, published);
  return {
    key: createListTabKey(action.componentKey),
    label: getRegisteredTabTitle(action.componentKey, pageType, published),
    publishedReport: action.publishedReport,
    publishedBill: action.publishedBill,
    closable: true,
    componentKey: action.componentKey,
    pageType,
    ...(pageType === 'EDIT' ? { operationType: OperationType.EDIT } : {}),
  };
}

/**
 * 统一的异步应用打开服务。
 *
 * 负责：查询应用信息 → 创建 Workspace → 添加 Header Tab → 激活。
 * 仅最新一次导航可以提交状态和反馈。
 * 启动调用方可以要求失败时回退 apps；用户主动导航默认保留当前有效页面。
 */
export async function openApp(appNumber: string, fallbackToApps = false): Promise<OpenAppResult> {
  const navigation = beginNavigation(appNumber);

  if (appNumber === 'builtin:inbox') {
    const store = useHeaderTabsStore.getState();
    if (store.tabs.some((tab) => tab.type === 'inbox' && tab.loaded)) store.activate(appNumber);
    else store.openInbox('messages');
    return { status: 'activated' };
  }

  // 内置应用：直接激活
  if (appNumber === 'home' || appNumber === 'apps') {
    useHeaderTabsStore.getState().activate(appNumber);
    return { status: 'activated' };
  }

  // 已打开的 Workspace 直接激活，不重复请求
  const existingWs = getWorkspace(useWorkbenchStore.getState().workspaces, appNumber);
  const existingTab = useHeaderTabsStore
    .getState()
    .tabs.find((currentTab) => currentTab.key === appNumber);
  if (existingWs && existingTab) {
    useHeaderTabsStore.getState().activate(appNumber);
    return { status: 'activated' };
  }

  try {
    const appInfo = await openByNumber(appNumber);
    if (navigation !== latestNavigation) return { status: 'superseded' };

    const headerStore = useHeaderTabsStore.getState();
    const workbenchStore = useWorkbenchStore.getState();

    const workspaceResult = workbenchStore.initWorkspace(appNumber, appInfo);
    if (workspaceResult === 'capacity-exceeded') return { status: 'capacity-exceeded' };
    headerStore.addAppTab(appNumber, appInfo.name);
    return { status: 'opened' };
  } catch (error) {
    if (navigation !== latestNavigation) return { status: 'superseded' };
    if (fallbackToApps) useHeaderTabsStore.getState().activate('apps');
    return { status: 'failed', error };
  }
}

/** 从已授权菜单入口打开页面，首页快捷入口与侧边栏共享同一目标解析规则。 */
export async function openMenuItem(appNumber: string, item: MenuVO): Promise<OpenMenuItemResult> {
  const navigation = beginNavigation(appNumber);
  let target = item;
  // 快速发起仅有入口摘要。已发布的单据、报表必须回到当前应用的授权菜单取发布声明。
  if (item.targetType === 'INTERNAL_PAGE' && item.component && !componentRegistry[item.component]) {
    if (!item.number) throw new Error('单据入口缺少菜单编码');
    let menu: MenuVO;
    try {
      menu = await getUserMenusByAppNumber(appNumber);
    } catch (error) {
      return navigation === latestNavigation
        ? { status: 'failed', error }
        : { status: 'superseded' };
    }
    if (navigation !== latestNavigation) return { status: 'superseded' };
    const entry = findMenuEntry(menu.routes ?? [], item.number);
    if (
      (!entry?.billObjectKey && !entry?.reportKey) ||
      entry.id !== item.id ||
      entry.component !== item.component ||
      entry.targetType !== 'INTERNAL_PAGE'
    ) {
      throw new Error('单据入口已变更或当前账号无权访问');
    }
    target = entry;
  }
  const action = resolveMenuAction(target, appNumber);
  const targetTab = createMenuTargetTab(action);
  return openTarget(
    navigation,
    targetTab,
    action.type === 'EXTERNAL_NEW_TAB' ? action.externalUrl : undefined,
  );
}

function findComponent(items: MenuVO[], component: string): MenuVO | undefined {
  for (const item of items) {
    if (item.level === 1 && item.targetType === 'INTERNAL_PAGE' && item.component === component)
      return item;
    const child = item.routes?.length && findComponent(item.routes, component);
    if (child) return child;
  }
}

/** 首页卡片只提供报表键，打开前重新核对授权菜单中的报表声明。 */
export async function openPublishedReport(
  reportKey: string,
  period: { startDate: string; endDate: string },
): Promise<OpenMenuItemResult> {
  const appNumber = reportKey.split('.')[1]!;
  const navigation = beginNavigation(appNumber);
  try {
    const root = await getUserMenusByAppNumber(appNumber);
    if (navigation !== latestNavigation) return { status: 'superseded' };
    const entry = findComponent(root.routes ?? [], reportKey.replaceAll('.', '/'));
    const action = entry && resolveMenuAction(entry, appNumber);
    if (action?.type !== 'INTERNAL_PAGE' || action.publishedReport?.reportKey !== reportKey)
      throw createAccessDeniedError('未找到有权访问的报表入口');
    const tab = createMenuTargetTab(action);
    if (!tab) throw createAccessDeniedError('缺少报表入口');
    // 每次从首页显式定位到所见的业务日期。普通侧栏激活保留用户修改过的筛选。
    return await openTarget(navigation, {
      ...tab,
      context: { startDate: period.startDate, endDate: period.endDate, revision: generateUUID() },
    });
  } catch (error) {
    return navigation === latestNavigation ? { status: 'failed', error } : { status: 'superseded' };
  }
}

/** 转换结果只能标识对象和单据。页面身份仍来自当前授权菜单及应用注册清单。 */
export async function openBusinessBill({
  objectKey,
  id,
  editable,
}: {
  objectKey: string;
  id: string;
  editable: boolean;
}): Promise<OpenMenuItemResult> {
  const appNumber = objectKey.split('.')[1]!;
  const navigation = beginNavigation(appNumber);
  const component = objectKey.replaceAll('.', '/');
  try {
    const root = await getUserMenusByAppNumber(appNumber);
    if (navigation !== latestNavigation) return { status: 'superseded' };
    const entry = findComponent(root.routes ?? [], component);
    const action = entry && resolveMenuAction(entry, appNumber);
    const editKey = component + '/edit';
    const bill = action?.type === 'INTERNAL_PAGE' ? action.publishedBill : undefined;
    const list = getRegisteredPage(component, bill);
    const edit = getRegisteredPage(editKey, bill);
    if (
      !action ||
      list?.pageType !== 'LIST' ||
      list.featureKey !== component ||
      edit?.pageType !== 'EDIT' ||
      edit.featureKey !== component
    ) {
      return { status: 'failed', error: createAccessDeniedError('未找到有权访问的单据入口') };
    }
    return await openTarget(navigation, {
      key: createBillTabKey(editKey, id),
      componentKey: editKey,
      label: edit.title,
      pageType: 'EDIT',
      operationType: editable ? OperationType.EDIT : OperationType.VIEW,
      billId: id,
      publishedBill: bill,
      closable: true,
    });
  } catch (error) {
    return navigation === latestNavigation ? { status: 'failed', error } : { status: 'superseded' };
  }
}

type DomainMenuIntent =
  | { operationType: OperationType.ADDNEW; context: Record<string, string> }
  | {
      operationType: OperationType.EDIT | OperationType.VIEW;
      billId: string;
      context?: Record<string, string>;
    }
  | { operationType?: undefined; context: Record<string, string> };

/** 仅由已装配领域提供目标。校验目标应用的实时菜单和编辑页归属后，原子切换应用和页签。 */
export async function openDomainMenu(
  { appNumber, menuNumber, componentKey }: DomainMenu,
  intent: DomainMenuIntent,
): Promise<OpenMenuItemResult> {
  const navigation = beginNavigation(appNumber);
  try {
    const root = await getUserMenusByAppNumber(appNumber);
    if (navigation !== latestNavigation) return { status: 'superseded' };
    const entry = findMenuEntry(root.routes ?? [], menuNumber);
    const action = entry && resolveMenuAction(entry, appNumber);
    const list = componentRegistry[componentKey];
    if (
      action?.type !== 'INTERNAL_PAGE' ||
      action.componentKey !== componentKey ||
      action.publishedBill ||
      action.publishedReport ||
      list?.pageType !== 'LIST'
    ) {
      throw createAccessDeniedError('未找到有权访问的功能入口');
    }
    const tab = createMenuTargetTab(action);
    if (!tab) throw createAccessDeniedError('缺少功能入口');
    if (intent.operationType === undefined) {
      return await openTarget(navigation, {
        ...tab,
        context: { ...intent.context, revision: generateUUID() },
      });
    }
    const editKey = componentKey + '/edit';
    const edit = componentRegistry[editKey];
    if (edit?.pageType !== 'EDIT' || edit.featureKey !== list.featureKey)
      throw createAccessDeniedError('未找到匹配的编辑页');
    return await openTarget(navigation, {
      componentKey: editKey,
      label: edit.title,
      closable: true,
      pageType: 'EDIT',
      operationType: intent.operationType,
      ...(intent.operationType === OperationType.ADDNEW
        ? { key: createAddNewTabKey(editKey), temporary: true, context: intent.context }
        : {
            key: createBillTabKey(editKey, intent.billId),
            billId: intent.billId,
            context: intent.context,
          }),
    });
  } catch (error) {
    return navigation === latestNavigation ? { status: 'failed', error } : { status: 'superseded' };
  }
}

async function openTarget(
  navigation: { appNumber: string },
  targetTab: ContentTabItem | null,
  externalUrl?: string,
): Promise<OpenMenuItemResult> {
  const { appNumber } = navigation;
  const currentWorkspace = getWorkspace(useWorkbenchStore.getState().workspaces, appNumber);
  let appInfo = currentWorkspace?.appInfo;
  if (!appInfo) {
    try {
      appInfo = await openByNumber(appNumber);
    } catch (error) {
      return navigation === latestNavigation
        ? { status: 'failed', error }
        : { status: 'superseded' };
    }
  }
  if (navigation !== latestNavigation) return { status: 'superseded' };

  const targetResult = useWorkbenchStore.getState().openMenuTarget(appNumber, appInfo, targetTab);
  if (targetResult === 'capacity-exceeded') return { status: 'capacity-exceeded' };
  useHeaderTabsStore.getState().addAppTab(appNumber, appInfo.name);

  if (externalUrl) {
    window.open(externalUrl, '_blank', 'noopener,noreferrer');
    return { status: 'external-opened' };
  }
  return { status: 'menu-opened' };
}

/**
 * 移除应用 — 先检查 Workspace 脏数据，通过后移除。
 * 返回 true 表示已关闭。
 */
export async function closeAppAndRemove(appNumber: string): Promise<boolean> {
  const target = useHeaderTabsStore.getState().tabs.find((tab) => tab.key === appNumber);
  if (target?.pinned) return false;
  // 取消固定后可在首次加载返回前关闭标签，迟到的结果不能重新打开它或补发失败提示。
  if (target && !target.loaded && latestNavigation?.appNumber === appNumber) {
    latestNavigation = undefined;
  }
  if (target?.type === 'inbox') {
    const guard = useHeaderTabsStore.getState().inboxBeforeClose;
    if (guard && !(await guard())) return false;
    useHeaderTabsStore.getState().removeAppTab(appNumber);
    return true;
  }
  const allowed = await useWorkbenchStore.getState().closeWorkspace(appNumber);
  if (!allowed) return false;

  useHeaderTabsStore.getState().removeAppTab(appNumber);
  return true;
}

/** 全局消息入口不要求消息服务应用权限，也不创建业务应用工作台。 */
export function openInboxCenter(
  section: 'messages' | 'tasks' = 'messages',
  receipt?: { messageId: string; receivedTime: string },
): void {
  beginNavigation('builtin:inbox');
  useHeaderTabsStore.getState().openInbox(section, receipt);
}
