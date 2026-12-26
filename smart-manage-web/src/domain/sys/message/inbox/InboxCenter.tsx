import { useCallback, useEffect, useRef, useState } from 'react';
import { Empty } from 'antd';
import { DomainView } from '@/domain/common/registry/DomainView';
import { ContentTabBoundary } from '@/domain/common/page/tab/ContentTabBoundary';
import { useQuery } from '@tanstack/react-query';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useHeaderTabsStore } from '@/stores/headerTabs';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import ContentTabsBarView from '@/pages/workbench/ContentTabsBarView';
import { inboxApi } from './api';
import { inboxQueryKeys } from './queryKeys';
import InboxDetailView from './InboxDetailView';
import InboxMessageList from './InboxMessageList';
import {
  closeInboxTabs,
  inboxCategoryLabels,
  inboxDetailTabKey,
  inboxListTab,
  navigateInbox,
  openInboxTab,
} from './inboxTabs';
import type { InboxTabsState } from './inboxTabs';
import type { InboxReceiptKey } from './types';
import './InboxCenter.css';

const MAX_DETAIL_TABS = 20;

export default function InboxCenter({
  initialSection,
  initialReceipt,
  navigationRevision = 0,
}: {
  initialSection: 'messages' | 'tasks';
  initialReceipt?: InboxReceiptKey;
  navigationRevision?: number;
}) {
  const active = useHeaderTabsStore((state) => state.activeKey === 'builtin:inbox');
  const feedback = useOperationFeedback();
  const confirmOperation = useOperationConfirm();
  const dirtyTabs = useRef(new Map<string, 'dirty' | 'failed'>());
  const [homeGeneration, setHomeGeneration] = useState(0);
  const markDirty = (key: string, dirty: boolean) => {
    if (dirty) dirtyTabs.current.set(key, 'dirty');
    else dirtyTabs.current.delete(key);
  };
  const releaseHome = useCallback(() => {
    // 故障页经确认后重新挂载，普通列表保留筛选和分页。
    if (dirtyTabs.current.get('__home__') === 'failed') setHomeGeneration((value) => value + 1);
    dirtyTabs.current.delete('__home__');
  }, []);
  const allowDiscard = useCallback(
    async (keys: string[], closeAll = false) => {
      const failed = keys.some((key) => dirtyTabs.current.get(key) === 'failed');
      const dirty = keys.some((key) => dirtyTabs.current.get(key) === 'dirty');
      if (!closeAll && !dirty && !failed) return true;
      return confirmOperation({
        type: 'warning',
        title: closeAll ? '关闭全部页签' : failed ? '关闭故障页面' : '存在未提交的内容',
        description: failed
          ? '未提交的内容将丢失，故障页的内容可能已无法恢复。关闭不会撤销已经发出的操作。'
          : dirty
            ? '继续会丢失当前填写的内容。'
            : '关闭全部消息详情，返回列表。',
        confirmText: closeAll ? '确定' : '继续',
        cancelText: '留在页面',
      });
    },
    [confirmOperation],
  );
  const [state, setState] = useState<InboxTabsState>(() =>
    navigateInbox(
      {
        tabs: [inboxListTab('messages-all')],
        activeKey: '__home__',
        revision: navigationRevision,
      },
      initialSection,
      initialReceipt,
      navigationRevision,
    ),
  );
  useEffect(() => {
    const guard = () => allowDiscard([...dirtyTabs.current.keys()]);
    useHeaderTabsStore.setState({ inboxBeforeClose: guard });
    return () => {
      if (useHeaderTabsStore.getState().inboxBeforeClose === guard)
        useHeaderTabsStore.setState({ inboxBeforeClose: undefined });
    };
  }, [allowDiscard]);
  // 同一Header入口的新导航只调整目标；不能通过组件key销毁整个消息中心。
  useEffect(() => {
    if (state.revision === navigationRevision) return;
    let cancelled = false;
    const targetKey = initialReceipt ? inboxDetailTabKey(initialReceipt) : undefined;
    const atCapacity =
      initialReceipt &&
      !state.tabs.some((tab) => tab.key === targetKey) &&
      state.tabs.filter((tab) => tab.receipt).length >= MAX_DETAIL_TABS;
    void (async () => {
      const replacesHome = !initialReceipt;
      const allowed = !replacesHome || (await allowDiscard(['__home__']));
      if (cancelled) return;
      if (allowed && replacesHome) releaseHome();
      setState((previous) =>
        !allowed
          ? { ...previous, revision: navigationRevision }
          : atCapacity
            ? { ...previous, revision: navigationRevision, blockedNavigation: true }
            : navigateInbox(previous, initialSection, initialReceipt, navigationRevision),
      );
    })();
    return () => {
      cancelled = true;
    };
  }, [state, navigationRevision, initialReceipt, initialSection, allowDiscard, releaseHome]);
  const category = state.tabs.find((tab) => tab.key === '__home__')!.category;
  const tasks = category.startsWith('task-');
  const unreadQuery = useQuery({
    queryKey: inboxQueryKeys.unread(),
    queryFn: inboxApi.unreadSummary,
    enabled: active,
  });
  const summary = getBlockingQueryError(unreadQuery) ? undefined : unreadQuery.data;
  const categories = tasks
    ? [
        { key: 'task-pending', count: undefined },
        { key: 'task-completed', count: undefined },
        { key: 'task-started', count: undefined },
      ]
    : [
        {
          key: 'messages-all',
          count: summary ? (summary.overflow ? 100 : summary.unreadCount) : undefined,
        },
        { key: 'messages-announcement', count: summary?.announcementUnreadCount },
        { key: 'messages-business', count: summary?.businessUnreadCount },
      ];
  const openList = async (key: string) => {
    if (!(await allowDiscard(['__home__']))) return;
    releaseHome();
    setState((previous) => openInboxTab(previous, inboxListTab(key)));
  };
  const updateTitle = useCallback((key: string, title: string) => {
    setState((previous) =>
      previous.tabs.some((tab) => tab.key === key && tab.label !== title)
        ? {
            ...previous,
            tabs: previous.tabs.map((tab) => (tab.key === key ? { ...tab, label: title } : tab)),
          }
        : previous,
    );
  }, []);
  const closeTabs = async (keys: string[], closeAll = false) => {
    const removed = keys.filter((key) => key !== '__home__');
    if (!(await allowDiscard(removed, closeAll))) return;
    removed.forEach((key) => dirtyTabs.current.delete(key));
    setState((previous) => closeInboxTabs(previous, keys));
  };
  return (
    <div className="sm-inbox-center">
      <aside className="sm-inbox-navigation">
        <div className="sm-inbox-section-switch" role="group" aria-label="消息中心类型">
          <button type="button" aria-pressed={!tasks} onClick={() => openList('messages-all')}>
            消息
          </button>
          <button type="button" aria-pressed={tasks} onClick={() => openList('task-pending')}>
            任务
          </button>
        </div>
        <nav className="sm-inbox-categories" aria-label={tasks ? '任务分类' : '消息分类'}>
          {categories.map((item) => (
            <button
              key={item.key}
              type="button"
              aria-current={category === item.key ? 'page' : undefined}
              onClick={() => openList(item.key)}
            >
              <span>{inboxCategoryLabels[item.key]}</span>
              {item.count !== undefined && (
                <span
                  className="sm-inbox-category-count"
                  aria-label={`${item.count >= 100 ? '99+' : item.count} 条未读`}
                >
                  {item.count >= 100 ? '99+' : item.count}
                </span>
              )}
            </button>
          ))}
        </nav>
      </aside>
      <main className="sm-inbox-main">
        <ContentTabsBarView
          contentTabs={state.tabs}
          activeContentTabKey={state.activeKey}
          onActivate={(key) => setState((previous) => ({ ...previous, activeKey: key }))}
          onRemove={(key) => closeTabs([key])}
          onCloseOthers={() =>
            closeTabs(state.tabs.filter((tab) => tab.key !== state.activeKey).map((tab) => tab.key))
          }
          onCloseAll={() => {
            const keys = state.tabs.filter((tab) => tab.closable).map((tab) => tab.key);
            void closeTabs(keys, true);
          }}
        />
        {state.blockedNavigation && (
          <div role="status" className="sm-inbox-filter-summary">
            最多打开20个消息详情页签，请先关闭部分页签后重新打开消息。
          </div>
        )}
        {state.tabs.map((tab) => (
          <section
            key={tab.key}
            className="sm-inbox-tab-panel"
            role="tabpanel"
            aria-label={tab.label}
            hidden={state.activeKey !== tab.key}
          >
            <ContentTabBoundary
              key={tab.receipt ? tab.key : `${tab.category}-${homeGeneration}`}
              onError={() => dirtyTabs.current.set(tab.key, 'failed')}
              fallback={
                <Empty description="当前页面发生异常，未保存内容可能无法恢复。其他页签仍可使用。" />
              }
            >
              {tab.receipt ? (
                <InboxDetailView
                  receipt={tab.receipt}
                  active={active && state.activeKey === tab.key}
                  onBack={() => setState((previous) => ({ ...previous, activeKey: '__home__' }))}
                  tabKey={tab.key}
                  onTitleChange={updateTitle}
                  onDirtyChange={(dirty) => markDirty(tab.key, dirty)}
                />
              ) : tab.category.startsWith('task-') ? (
                <DomainView
                  key={tab.category}
                  viewKey="inbox.tasks"
                  fallback={
                    <div className="sm-inbox-empty">
                      <Empty
                        image={Empty.PRESENTED_IMAGE_SIMPLE}
                        description="工作流任务暂未开放"
                      />
                    </div>
                  }
                  context={{
                    category: tab.category,
                    listRevision: String(state.homeRevision ?? 0),
                  }}
                  active={active && state.activeKey === tab.key}
                  onDirtyChange={(dirty) => markDirty(tab.key, dirty)}
                />
              ) : (
                <InboxMessageList
                  key={tab.category}
                  category={tab.category}
                  title={inboxCategoryLabels[tab.category]!}
                  active={active && state.activeKey === tab.key}
                  onOpen={(receipt, title) => {
                    const key = inboxDetailTabKey(receipt);
                    if (
                      !state.tabs.some((item) => item.key === key) &&
                      state.tabs.filter((item) => item.receipt).length >= MAX_DETAIL_TABS
                    ) {
                      feedback.warning('最多打开20个消息详情页签，请先关闭部分页签');
                      return;
                    }
                    setState((previous) =>
                      openInboxTab(previous, {
                        key,
                        label: title,
                        closable: true,
                        category: tab.category,
                        receipt,
                      }),
                    );
                  }}
                />
              )}
            </ContentTabBoundary>
          </section>
        ))}
      </main>
    </div>
  );
}
