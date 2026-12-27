import { lazy, Suspense, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type { ReactNode } from 'react';
import { Layout, Spin } from 'antd';
import Header from './Header';
import { useHeaderTabsStore } from '@/stores/headerTabs';
import { openApp } from '@/services/navigationService';
import { parseStartupNavigation } from '@/services/startupNavigation';
import { fetchPinnedApps } from '@/domain/sys/base/user/appPinApi';
import './MainLayout.css';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { retainedPageLimitMessage } from '@/stores/workbench';

const { Content } = Layout;

const Home = lazy(() => import('@/pages/home/Home'));
const AppsView = lazy(() => import('@/pages/app/AppsView'));
const Workbench = lazy(() => import('@/pages/workbench/Workbench'));
const InboxCenter = lazy(() => import('@/domain/sys/message/inbox/InboxCenter'));

/** Suspense fallback — 页面懒加载时显示 */
const renderLazyPage = (node: ReactNode) => (
  <Suspense
    fallback={
      <div className="sm-view-loading">
        <Spin />
      </div>
    }
  >
    {node}
  </Suspense>
);

const PersistentView = ({ appKey, children }: { appKey: string; children: ReactNode }) => {
  const active = useHeaderTabsStore((state) => state.activeKey === appKey);
  return <li className={`sm-view ${active ? 'sm-view--active' : ''}`}>{children}</li>;
};

const MainLayout = () => {
  const feedback = useOperationFeedback();
  const initialAppOpened = useRef(false);
  const startupTarget = useMemo(() => parseStartupNavigation(window.location.search), []);
  const [pendingEntryNumber, setPendingEntryNumber] = useState<string>();
  const [restoringPins, setRestoringPins] = useState(true);
  const tabs = useHeaderTabsStore((state) => state.tabs);
  const activeHeaderTabKey = useHeaderTabsStore((state) => state.activeKey);
  const loadedAppTabs = tabs.filter((tab) => tab.type === 'app' && tab.loaded);
  const inboxTarget = useHeaderTabsStore((state) => state.inboxTarget);

  useEffect(() => {
    if (initialAppOpened.current) return;
    initialAppOpened.current = true;
    const restorePins = async () => {
      try {
        const pinnedApps = await fetchPinnedApps();
        useHeaderTabsStore.getState().initializePinnedApps(pinnedApps);
      } catch {
        // 固定配置加载失败不能阻断 URL 指定应用及基础页面启动。
      } finally {
        setRestoringPins(false);
      }
    };
    const openStartupApp = async () => {
      const result = await openApp(startupTarget.appNumber, true);
      if (result.status === 'opened') setPendingEntryNumber(startupTarget.entryNumber);
      if (result.status === 'failed') feedback.fromError(result.error, '指定应用打开失败');
      if (result.status === 'capacity-exceeded') {
        feedback.warning(`${retainedPageLimitMessage()}，已停留在应用列表`);
        useHeaderTabsStore.getState().activate('apps');
      }
    };
    // 立即发起启动导航，让后续用户操作可以取代它。固定偏好只恢复标签，不负责激活。
    void openStartupApp();
    void restorePins();
  }, [feedback, startupTarget]);

  useEffect(() => {
    if (!pendingEntryNumber) return;
    // 等待菜单期间离开启动应用后，不在后台或下一次手动进入时重放 URL 入口。
    return useHeaderTabsStore.subscribe(({ activeKey }) => {
      if (activeKey !== startupTarget.appNumber) setPendingEntryNumber(undefined);
    });
  }, [pendingEntryNumber, startupTarget.appNumber]);

  const consumeStartupEntry = useCallback(() => setPendingEntryNumber(undefined), []);

  return (
    <div className="sm-desktop-scroll">
      <Layout className="sm-layout">
        <Header restoringPins={restoringPins} />
        <Content className="sm-layout-content">
          <ol className="sm-views">
            {/* 首页 */}
            <PersistentView appKey="home">{renderLazyPage(<Home />)}</PersistentView>

            {/* 应用选择页 */}
            <PersistentView appKey="apps">{renderLazyPage(<AppsView />)}</PersistentView>

            {tabs.some((tab) => tab.type === 'inbox' && tab.loaded) && (
              <PersistentView appKey="builtin:inbox">
                {renderLazyPage(
                  <InboxCenter
                    navigationRevision={inboxTarget.revision}
                    initialSection={inboxTarget.section}
                    initialReceipt={inboxTarget.receipt}
                  />,
                )}
              </PersistentView>
            )}

            {/* 动态应用工作台 — 每个已打开的应用一个 li */}
            {loadedAppTabs.map((tab) => (
              <PersistentView key={tab.key} appKey={tab.key}>
                {renderLazyPage(
                  <Workbench
                    appNumber={tab.key}
                    appActive={activeHeaderTabKey === tab.key}
                    initialEntryNumber={
                      tab.key === startupTarget.appNumber ? pendingEntryNumber : undefined
                    }
                    onInitialEntryConsumed={consumeStartupEntry}
                  />,
                )}
              </PersistentView>
            ))}
          </ol>
        </Content>
      </Layout>
    </div>
  );
};

export default MainLayout;
