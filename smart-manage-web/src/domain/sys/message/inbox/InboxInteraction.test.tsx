// @vitest-environment jsdom
// 交互测试保留真实组件与 DOM；jsdom 不验收视觉，避免运行时样式触发昂贵的选择器计算。
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { act, StrictMode, type ReactNode } from 'react';
import { ConfigProvider } from 'antd';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import InboxHeaderButton from './InboxHeaderButton';
import InboxPreviewDrawer from './InboxPreviewDrawer';
import InboxCenter from './InboxCenter';
import { useHeaderTabsStore } from '@/stores/headerTabs';
import InboxDetailView from './InboxDetailView';
import { inboxQueryKeys } from './queryKeys';
import { ApiError } from '@/api/ApiError';

const mocks = vi.hoisted(() => ({
  unreadSummary: vi.fn(),
  list: vi.fn(),
  detail: vi.fn(),
  markRead: vi.fn(),
  markUnread: vi.fn(),
  feedback: { fromError: vi.fn(), warning: vi.fn() },
}));
vi.mock('./api', () => ({ inboxApi: mocks }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => mocks.feedback,
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));
vi.mock('@/services/navigationService', () => ({ openInboxCenter: vi.fn() }));

let client: QueryClient;
let container: HTMLDivElement;
let root: ReturnType<typeof createRoot>;

async function mount(content: ReactNode, strict = false) {
  const tree = (
    <QueryClientProvider client={client}>
      <ConfigProvider theme={{ zeroRuntime: true }}>{content}</ConfigProvider>
    </QueryClientProvider>
  );
  await act(async () => root.render(strict ? <StrictMode>{tree}</StrictMode> : tree));
}

beforeEach(() => {
  installJsdomBrowserStubs();
  Element.prototype.scrollIntoView = vi.fn();
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  container = document.createElement('div');
  root = createRoot(container);
});

afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  container.remove();
  useHeaderTabsStore.setState({ activeKey: 'home' });
  vi.useRealTimers();
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
  vi.resetAllMocks();
});

it('真实查询按60秒轮询，服务端返回0后停止定时请求，重新聚焦可读取新间隔', async () => {
  vi.useFakeTimers();
  client.setDefaultOptions({ queries: { retry: false, refetchOnWindowFocus: false } });
  mocks.unreadSummary
    .mockResolvedValueOnce({ unreadCount: 2, overflow: false, pollingIntervalSeconds: 60 })
    .mockResolvedValue({ unreadCount: 3, overflow: false, pollingIntervalSeconds: 0 });
  await mount(<InboxHeaderButton />);
  await act(async () => {
    await vi.advanceTimersByTimeAsync(10);
  });
  expect(mocks.unreadSummary).toHaveBeenCalledTimes(1);
  await act(async () => {
    await vi.advanceTimersByTimeAsync(59980);
  });
  expect(mocks.unreadSummary).toHaveBeenCalledTimes(1);
  await act(async () => {
    await vi.advanceTimersByTimeAsync(30);
  });
  expect(mocks.unreadSummary).toHaveBeenCalledTimes(2);
  await act(async () => {
    await vi.advanceTimersByTimeAsync(180000);
  });
  expect(mocks.unreadSummary).toHaveBeenCalledTimes(2);
  expect(mocks.list).not.toHaveBeenCalled();
  await act(async () => {
    window.dispatchEvent(new FocusEvent('focus'));
    window.dispatchEvent(new FocusEvent('focus'));
    await vi.advanceTimersByTimeAsync(10);
  });
  expect(mocks.unreadSummary).toHaveBeenCalledTimes(3);
  mocks.unreadSummary.mockResolvedValue({
    unreadCount: 1,
    overflow: false,
    pollingIntervalSeconds: 60,
  });
  await act(async () => {
    window.dispatchEvent(new Event('visibilitychange'));
    await vi.advanceTimersByTimeAsync(20);
  });
  expect(mocks.unreadSummary).toHaveBeenCalledTimes(4);
  await act(async () => {
    window.dispatchEvent(new FocusEvent('focus'));
    await vi.advanceTimersByTimeAsync(60020);
  });
  expect(mocks.unreadSummary).toHaveBeenCalledTimes(5);
});

it('摘要被拒后顶栏与侧栏同步撤下旧数字，手动重试成功后恢复', async () => {
  useHeaderTabsStore.setState({ activeKey: 'builtin:inbox' });
  mocks.list.mockResolvedValue({ records: [], hasMore: false });
  mocks.unreadSummary.mockResolvedValue({
    unreadCount: 7,
    businessUnreadCount: 7,
    pollingIntervalSeconds: 0,
  });
  await mount(
    <>
      <InboxHeaderButton />
      <InboxCenter initialSection="messages" />
    </>,
  );
  const counts = () => container.querySelector('nav')!.textContent;
  await vi.waitFor(() => expect(counts()).toContain('业务通知7'));
  const refresh = () =>
    act(async () => {
      await client.refetchQueries({ queryKey: inboxQueryKeys.unread() });
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
  mocks.unreadSummary.mockRejectedValueOnce(
    new ApiError({ source: 'HTTP', httpStatus: 403, message: '不可访问' }),
  );
  await refresh();
  expect(counts()).not.toContain('业务通知7');
  const rejectedCount = mocks.unreadSummary.mock.calls.length;
  await act(async () => {
    window.dispatchEvent(new FocusEvent('focus'));
  });
  expect(mocks.unreadSummary).toHaveBeenCalledTimes(rejectedCount);
  await refresh();
  expect(counts()).toContain('业务通知7');
});

it('详情成功后原样提交收件键且StrictMode不重复标记，正文按纯文本呈现', async () => {
  const receipt = { messageId: '9007199254740993', receivedTime: '2026-09-01 12:00:00.123456' };
  const detail = {
    ...receipt,
    title: '通知',
    content: '<script>invalid</script>',
    level: 'NORMAL',
    readStatus: false,
  };
  mocks.detail.mockResolvedValue(detail);
  mocks.markRead.mockResolvedValue(undefined);
  client.setQueryData(inboxQueryKeys.detail(receipt.messageId, receipt.receivedTime), detail);
  await mount(<InboxDetailView receipt={receipt} active onBack={() => undefined} />, true);
  await vi.waitFor(() => expect(mocks.markRead).toHaveBeenCalledTimes(1));
  expect(mocks.markRead).toHaveBeenCalledWith([receipt]);
  expect(container.textContent).toContain('<script>invalid</script>');
  expect(container.querySelector('script')).toBeNull();
});

it('详情被拒绝时不发送已读命令', async () => {
  mocks.detail.mockRejectedValue(new ApiError({ source: 'HTTP', httpStatus: 403, message: '' }));
  await mount(
    <InboxDetailView
      receipt={{ messageId: '30', receivedTime: '2026-09-01 12:00:00.123456' }}
      active
      onBack={() => undefined}
    />,
  );
  await vi.waitFor(() => expect(container.textContent).toContain('加载失败'));
  expect(mocks.markRead).not.toHaveBeenCalled();
});

it('预览只查询未读消息，不显示最新条数说明，已读后刷新不再展示', async () => {
  const record = {
    messageId: '30',
    receivedTime: '2026-09-01 12:00:00.123456',
    title: '待阅读通知',
    summary: '通知摘要',
    readStatus: false,
  };
  mocks.list.mockResolvedValue({ records: [record], hasMore: false });
  await mount(<InboxPreviewDrawer open onClose={() => undefined} />);
  await vi.waitFor(() => expect(container.textContent).toContain('待阅读通知'));
  expect(mocks.list).toHaveBeenCalledWith({ pageSize: 10, unreadOnly: true, monthOnly: false });
  expect(container.textContent).not.toContain('最新 10 条消息');
  mocks.list.mockResolvedValue({ records: [], hasMore: false });
  await act(async () => {
    await client.invalidateQueries({ queryKey: inboxQueryKeys.all });
  });
  await vi.waitFor(() => expect(container.textContent).toContain('暂无未读消息'));
  expect(container.textContent).not.toContain('待阅读通知');
  expect(mocks.markRead).not.toHaveBeenCalled();
});

it('中心平铺分类显示独立未读数，切换任务隐藏消息分类并停止列表请求', async () => {
  useHeaderTabsStore.setState({ activeKey: 'builtin:inbox' });
  mocks.unreadSummary.mockResolvedValue({
    unreadCount: 99,
    overflow: true,
    pollingIntervalSeconds: 0,
    announcementUnreadCount: 100,
    businessUnreadCount: 7,
  });
  mocks.list.mockResolvedValue({ records: [], hasMore: false });
  await mount(<InboxCenter initialSection="messages" />);
  await vi.waitFor(() =>
    expect(container.querySelector('nav')?.textContent).toContain('系统公告99+'),
  );
  expect(container.querySelector('[role="menu"]')).toBeNull();
  const categories = container.querySelector('nav')!;
  expect(categories.textContent).toContain('业务通知7');
  const business = Array.from(categories.querySelectorAll('button')).find((button) =>
    button.textContent?.startsWith('业务通知'),
  )!;
  await act(async () => business.click());
  expect(mocks.list).toHaveBeenLastCalledWith(
    expect.objectContaining({
      filters: JSON.stringify([
        { field: 'readStatus', type: 'boolean', operator: 'IN', values: [false] },
        { field: 'receivedTime', type: 'date', operator: 'THIS_MONTH' },
      ]),
      audienceType: 'USERS',
    }),
  );
  expect(container.querySelectorAll('.sm-content-tab')).toHaveLength(1);
  const calls = mocks.list.mock.calls.length;
  const tasks = Array.from(container.querySelectorAll('button')).find(
    (button) => button.textContent === '任务',
  )!;
  await act(async () => tasks.click());
  expect(container.querySelector('nav')?.textContent).toBe('待处理已处理我发起的');
  expect(container.textContent).toContain('工作流任务暂未开放');
  expect(mocks.list).toHaveBeenCalledTimes(calls);
});

it('标题打开独立页签，返回列表保留节点和滚动，预览导航不丢已有页签', async () => {
  useHeaderTabsStore.setState({ activeKey: 'builtin:inbox' });
  const receipt = { messageId: '30', receivedTime: '2026-09-01 12:00:00.123456' };
  const record = {
    ...receipt,
    title: '页签通知',
    summary: '仅展示的摘要',
    content: '完整正文',
    level: 'NORMAL',
    readStatus: true,
  };
  mocks.unreadSummary.mockResolvedValue({
    unreadCount: 0,
    overflow: false,
    pollingIntervalSeconds: 0,
    announcementUnreadCount: 0,
    businessUnreadCount: 0,
  });
  mocks.list.mockResolvedValue({ records: [record], hasMore: false });
  mocks.detail.mockResolvedValue(record);
  const render = (revision: number, target?: typeof receipt) =>
    mount(
      <InboxCenter
        initialSection="messages"
        initialReceipt={target}
        navigationRevision={revision}
      />,
    );
  await render(0);
  await vi.waitFor(() => expect(container.querySelector('.sm-inbox-title-link')).not.toBeNull());
  const list = container.querySelector<HTMLElement>('[role="tabpanel"]')!;
  const body = list.querySelector<HTMLElement>('.ant-table-body')!;
  body.scrollTop = 137;
  expect(list.querySelectorAll('.ant-table-header .ant-table-filter-trigger')).toHaveLength(5);
  expect(
    Array.from(list.querySelectorAll('button')).some(
      (button) => button.textContent === '仅展示的摘要',
    ),
  ).toBe(false);
  await act(async () => list.querySelector<HTMLButtonElement>('.sm-inbox-title-link')!.click());
  await vi.waitFor(() => expect(container.textContent).toContain('完整正文'));
  expect(list.hidden).toBe(true);
  expect(container.querySelectorAll('.sm-content-tab')).toHaveLength(2);
  const listTab = Array.from(container.querySelectorAll<HTMLElement>('[role="tab"]')).find(
    (tab) => tab.getAttribute('aria-label') === '消息列表',
  )!;
  await act(async () => listTab.click());
  expect(list.hidden).toBe(false);
  expect(list.querySelector('.ant-table-body')).toBe(body);
  expect(body.scrollTop).toBe(137);
  await act(async () => list.querySelector<HTMLButtonElement>('.sm-inbox-title-link')!.click());
  expect(container.querySelectorAll('.sm-content-tab')).toHaveLength(2);
  await render(1, { ...receipt, messageId: '31' });
  expect(container.querySelectorAll('.sm-content-tab')).toHaveLength(3);
  expect(container.querySelector('[role="tabpanel"]')).toBe(list);
  const closes = container.querySelectorAll<HTMLButtonElement>('.sm-content-tab-close');
  await act(async () => closes[1]!.click());
  expect(container.querySelectorAll('.sm-content-tab')).toHaveLength(2);
  expect(list.hidden).toBe(false);
});

it('列过滤通过普通列表控件提交服务端条件并可重置', async () => {
  useHeaderTabsStore.setState({ activeKey: 'builtin:inbox' });
  mocks.unreadSummary.mockResolvedValue({
    unreadCount: 0,
    overflow: false,
    pollingIntervalSeconds: 0,
  });
  mocks.list.mockResolvedValue({ records: [], hasMore: false });
  document.body.append(container);
  await mount(<InboxCenter initialSection="messages" />);
  await vi.waitFor(() =>
    expect(container.querySelector('.ant-table-header .ant-table-filter-trigger')).not.toBeNull(),
  );
  expect(container.querySelector('[aria-label="消息阅读状态"]')).toBeNull();
  expect(container.querySelector('[aria-label="消息时间范围"]')).toBeNull();
  const statusTrigger = container.querySelector<HTMLElement>(
    '.ant-table-header .ant-table-filter-trigger',
  )!;
  expect(container.textContent).toContain('状态：未读');
  expect(container.textContent).not.toContain('状态：是');
  await act(async () => statusTrigger.click());
  const statusPopup = document.querySelector('.sm-list-column-filter')!;
  expect(statusPopup.querySelectorAll('.ant-checkbox-wrapper')).toHaveLength(3);
  expect(statusPopup.textContent).toContain('全选');
  const selectAll = statusPopup.querySelector<HTMLInputElement>('input[type="checkbox"]')!;
  await act(async () => selectAll.click());
  const confirmStatus = Array.from(statusPopup.querySelectorAll('button')).find(
    (button) => button.textContent?.replace(/\s/g, '') === '确定',
  )!;
  await act(async () => confirmStatus.click());
  const conditions = JSON.parse(mocks.list.mock.lastCall?.[0].filters ?? '[]');
  expect(conditions.find((item: { field: string }) => item.field === 'readStatus').values).toEqual([
    false,
    true,
  ]);
  // 默认条件与表头共用摘要；逐个清除后请求不再隐含未读或本月限制。
  for (const close of container.querySelectorAll<HTMLElement>(
    '.sm-list-filter-summary-tag .ant-tag-close-icon',
  )) {
    await act(async () => close.click());
  }
  expect(mocks.list.mock.lastCall?.[0]).not.toHaveProperty('unreadOnly');
  expect(mocks.list.mock.lastCall?.[0]).not.toHaveProperty('monthOnly');
  expect(mocks.list.mock.lastCall?.[0].filters).toBeUndefined();
  const filter = container.querySelectorAll<HTMLElement>(
    '.ant-table-header .ant-table-filter-trigger',
  )[1]!;
  await act(async () => filter.click());
  const popup = Array.from(document.querySelectorAll('.sm-list-column-filter')).find((element) =>
    element.textContent?.includes('不为空'),
  )!;
  const notEmpty = Array.from(popup.querySelectorAll('button')).find(
    (button) => button.textContent === '不为空',
  )!;
  await act(async () => notEmpty.click());
  const apply = Array.from(popup.querySelectorAll('button')).find(
    (button) => button.textContent?.replace(/\s/g, '') === '确定',
  )!;
  await act(async () => apply.click());
  expect(mocks.list).toHaveBeenLastCalledWith(
    expect.objectContaining({
      filters: JSON.stringify([{ field: 'title', type: 'string', operator: 'NOT_EMPTY' }]),
    }),
  );
  expect(container.textContent).toContain('标题：不为空');
  await act(async () =>
    container
      .querySelector<HTMLElement>('.sm-list-filter-summary-tag .ant-tag-close-icon')!
      .click(),
  );
  expect(mocks.list).toHaveBeenLastCalledWith(expect.objectContaining({ filters: undefined }));
});
