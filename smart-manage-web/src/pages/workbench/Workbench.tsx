import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { memo, useCallback, useEffect, useRef } from 'react';
import { Spin } from 'antd';
import { useQuery } from '@tanstack/react-query';
import { menuQueryKeys } from '@/domain/sys/base/menu/queryKeys';
import { syncOpenedAppName } from '@/services/navigationService';
import {
  getWorkspace,
  retainedPageLimitMessage,
  retainedPageWarningMessage,
  useWorkbenchStore,
} from '@/stores/workbench';
import { getUserMenusByAppNumber } from '@/domain/sys/base/menu/api';
import AppSidebar from '@/domain/common/component/AppSidebar';
import ContentTabsBar from './ContentTabsBar';
import PageRenderer from './PageRenderer';
import ApplicationHome from './ApplicationHome';
import { getMenuPageType } from '@/domain/common/registry/menuEntries';
import type { MenuVO } from '@/types/api';
import ExternalLinkFrame from './ExternalLinkFrame';
import { findMenuEntry, resolveMenuAction } from '@/services/menuNavigation';
import { isContentPageActive } from './pageActivity';
import ContentTabErrorBoundary from './ContentTabErrorBoundary';
import './Workbench.css';

interface Props {
  appNumber: string;
  /** 所属顶部应用当前是否可见。 */
  appActive: boolean;
  initialEntryNumber?: string;
  onInitialEntryConsumed: () => void;
}

const Workbench = ({ appNumber, appActive, initialEntryNumber, onInitialEntryConsumed }: Props) => {
  const feedback = useOperationFeedback();
  const startupEntryConsumed = useRef(false);
  const ws = useWorkbenchStore((state) => getWorkspace(state.workspaces, appNumber));
  const capacityNotice = useWorkbenchStore((state) => state.capacityNotice);
  const consumeCapacityNotice = useWorkbenchStore((state) => state.consumeCapacityNotice);
  const openListTab = useWorkbenchStore((state) => state.openListTab);
  const openSingletonEditTab = useWorkbenchStore((state) => state.openSingletonEditTab);
  const openCustomTab = useWorkbenchStore((state) => state.openCustomTab);
  const openExternalLinkTab = useWorkbenchStore((state) => state.openExternalLinkTab);

  useEffect(() => {
    if (!capacityNotice || capacityNotice.appNumber !== appNumber) return;
    feedback.warning(
      capacityNotice.type === 'warning' ? retainedPageWarningMessage() : retainedPageLimitMessage(),
      {
        key: `workbench-capacity-${capacityNotice.revision}`,
      },
    );
    consumeCapacityNotice(capacityNotice.revision);
  }, [appNumber, capacityNotice, consumeCapacityNotice, feedback]);

  const menuQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: menuQueryKeys.userByApp(appNumber),
    queryFn: () => getUserMenusByAppNumber(appNumber),
    staleTime: 5 * 60 * 1000,
  });

  // 根菜单携带应用名称。重开时不以旧菜单缓存覆盖刚读取的名称，停用返回空根时保留现有页签。
  const appName = menuQuery.data?.name;
  useEffect(() => {
    if (menuQuery.isSuccess && menuQuery.isFetchedAfterMount && appName) {
      syncOpenedAppName(appNumber, appName);
    }
  }, [appNumber, appName, menuQuery.isSuccess, menuQuery.isFetchedAfterMount]);

  const handleMenuItemClick = useCallback(
    (item: MenuVO, startupNavigation = false) => {
      try {
        const action = resolveMenuAction(item, appNumber);
        if (action.type === 'EXTERNAL_NEW_TAB') {
          if (startupNavigation) {
            feedback.info(`“${item.name}”是外部链接，请从左侧菜单点击打开`);
            return;
          }
          window.open(action.externalUrl, '_blank', 'noopener,noreferrer');
          return;
        }
        if (action.type === 'EXTERNAL_IFRAME') {
          openExternalLinkTab(appNumber, action.menuId, action.title, action.externalUrl);
          return;
        }
        const pageType = getMenuPageType(
          action.componentKey,
          action.publishedBill ?? action.publishedReport,
        );
        if (pageType === 'CUSTOM') {
          openCustomTab(appNumber, action.componentKey, action.publishedReport);
        } else if (pageType === 'EDIT') {
          openSingletonEditTab(appNumber, action.componentKey);
        } else {
          openListTab(appNumber, action.componentKey, action.publishedBill);
        }
      } catch (error) {
        feedback.fromError(error, '菜单配置无效');
      }
    },
    [appNumber, feedback, openCustomTab, openExternalLinkTab, openListTab, openSingletonEditTab],
  );

  useEffect(() => {
    if (!initialEntryNumber || startupEntryConsumed.current) return;
    if (menuQuery.isError) {
      // 本地菜单错误区负责反馈；重试成功后仍可解析原始入口，不额外弹出重复警告。
      return;
    }
    if (!menuQuery.isSuccess) return;

    startupEntryConsumed.current = true;
    onInitialEntryConsumed();
    const entry = findMenuEntry(menuQuery.data.routes ?? [], initialEntryNumber);
    if (!entry) {
      feedback.warning('指定入口不存在或当前账号无权访问，已停留在应用首页');
      return;
    }
    handleMenuItemClick(entry, true);
  }, [
    feedback,
    handleMenuItemClick,
    initialEntryNumber,
    menuQuery.data,
    menuQuery.isError,
    menuQuery.isSuccess,
    onInitialEntryConsumed,
  ]);

  if (!ws) return null;

  return (
    <div className="sm-workspace">
      <AppSidebar
        menuTree={menuQuery.data ?? null}
        loading={menuQuery.isLoading}
        error={getBlockingQueryError(menuQuery)}
        onRetry={() => void menuQuery.refetch()}
        onItemClick={handleMenuItemClick}
      />
      <div className="sm-workspace-body">
        <ContentTabsBar appNumber={appNumber} />
        <Spin spinning={menuQuery.isLoading}>
          <ol className="sm-workspace-content">
            {ws.contentTabs.map((tab) => {
              const contentTabActive = ws.activeContentTabKey === tab.key;
              const effectiveActive = isContentPageActive(appActive, contentTabActive);
              return (
                <li
                  key={tab.key}
                  className={`sm-content-pane ${contentTabActive ? 'sm-content-pane--active' : ''}`}
                >
                  <ContentTabErrorBoundary
                    appNumber={appNumber}
                    tabKey={tab.key}
                    closable={tab.closable}
                  >
                    {tab.key === '__home__' ? (
                      <ApplicationHome
                        appNumber={appNumber}
                        domainNumber={ws.appInfo.domainNumber}
                        active={effectiveActive}
                      />
                    ) : tab.externalUrl ? (
                      <ExternalLinkFrame title={tab.label} externalUrl={tab.externalUrl} />
                    ) : (
                      <PageRenderer
                        appNumber={appNumber}
                        tabKey={tab.key}
                        title={tab.label}
                        componentKey={tab.componentKey}
                        published={tab.publishedBill ?? tab.publishedReport}
                        pageType={tab.pageType}
                        operationType={tab.operationType}
                        billId={tab.billId}
                        context={tab.context}
                        temporary={tab.temporary}
                        active={effectiveActive}
                      />
                    )}
                  </ContentTabErrorBoundary>
                </li>
              );
            })}
          </ol>
        </Spin>
      </div>
    </div>
  );
};

export default memo(Workbench);
