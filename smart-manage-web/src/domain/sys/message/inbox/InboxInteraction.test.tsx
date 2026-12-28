// @vitest-environment jsdom
// 交互测试保留真实组件与 DOM；jsdom 不验收视觉，避免运行时样式触发昂贵的选择器计算。
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { act, lazy, StrictMode, type ReactNode } from 'react';
import * as extensions from '@/domain/common/registry/domainExtensions';
import { ConfigProvider } from 'antd';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import InboxHeaderButton from './InboxHeaderButton';
import InboxPreviewDrawer from './InboxPreviewDrawer';
import InboxCenter from './InboxCenter';
import { openInboxCenter } from '@/services/navigationService';
import { useHeaderTabsStore } from '@/stores/headerTabs';
import InboxDetailView from './InboxDetailView';
import { inboxQueryKeys } from './queryKeys';
import { ApiError } from '@/api/ApiError';
import { createQueryFeedbackRuntime } from '@/api/queryErrorFeedback';
import { refreshInboxAfterRead } from './refreshInboxAfterRead';

const mocks = vi.hoisted(() => ({
  unreadSummary: vi.fn(),
  list: vi.fn(),
  detail: vi.fn(),
  markRead: vi.fn(),
  markUnread: vi.fn(),
  confirm: vi.fn(),
  feedback: { fromError: vi.fn(), warning: vi.fn() },
}));
vi.mock('./api', () => ({ inboxApi: mocks }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => mocks.feedback,
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => mocks.confirm,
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

it.each([
  { scenario: '网络故障', error: new ApiError({ source: 'NETWORK', message: '' }) },
  ...[100500, 100503, 100504, 100505].map((apiCode) => ({
    scenario: `HTTP 200 业务码 ${apiCode}`,
    error: new ApiError({ source: 'API', httpStatus: 200, apiCode, message: '' }),
  })),
])('首轮摘要和重试均遇到 $scenario 时退避恢复，成功后只按服务端间隔轮询', async ({ error }) => {
  vi.useFakeTimers();
  client = createQueryFeedbackRuntime().queryClient;
  mocks.unreadSummary
    .mockRejectedValueOnce(error)
    .mockRejectedValueOnce(error)
    .mockResolvedValue({ unreadCount: 3, pollingIntervalSeconds: 10 });
  await mount(<InboxHeaderButton />);
  await act(async () => vi.advanceTimersByTimeAsync(30_900));
  expect(mocks.unreadSummary).toHaveBeenCalledTimes(2);
  await act(async () => vi.advanceTimersByTimeAsync(200));
  expect(mocks.unreadSummary).toHaveBeenCalledTimes(3);
  await act(async () => vi.advanceTimersByTimeAsync(10_000));
  expect(mocks.unreadSummary).toHaveBeenCalledTimes(4);
});

it.each([100403, 100404, 100502])(
  '摘要返回业务码 %s 时，首轮结束后不再轮询，聚焦也不重试',
  async (apiCode) => {
    vi.useFakeTimers();
    client = createQueryFeedbackRuntime().queryClient;
    mocks.unreadSummary.mockRejectedValue(
      new ApiError({ source: 'API', httpStatus: 200, apiCode, message: '' }),
    );
    await mount(<InboxHeaderButton />);
    await act(async () => vi.advanceTimersByTimeAsync(2_000));
    const initialRequests = mocks.unreadSummary.mock.calls.length;
    expect(initialRequests).toBe(apiCode === 100502 ? 2 : 1);
    await act(async () => {
      window.dispatchEvent(new FocusEvent('focus'));
      window.dispatchEvent(new Event('visibilitychange'));
      await vi.advanceTimersByTimeAsync(600_000);
    });
    expect(mocks.unreadSummary).toHaveBeenCalledTimes(initialRequests);
  },
);

it('摘要未取得间隔时聚焦可恢复临时故障，明确拒绝停止后台请求', async () => {
  vi.useFakeTimers();
  mocks.unreadSummary
    .mockRejectedValueOnce(new ApiError({ source: 'TIMEOUT', message: '' }))
    .mockRejectedValue(new ApiError({ source: 'HTTP', httpStatus: 403, message: '' }));
  await mount(<InboxHeaderButton />);
  await act(async () => vi.advanceTimersByTimeAsync(10));
  const focus = () => window.dispatchEvent(new FocusEvent('focus'));
  await act(async () => {
    focus();
    await vi.advanceTimersByTimeAsync(10);
  });
  expect(mocks.unreadSummary).toHaveBeenCalledTimes(2);
  await act(async () => {
    focus();
    await vi.advanceTimersByTimeAsync(600_000);
  });
  expect(mocks.unreadSummary).toHaveBeenCalledTimes(2);
});

it('已有轮询间隔时遇到配置错误也暂停，不按旧间隔继续发送', async () => {
  vi.useFakeTimers();
  mocks.unreadSummary
    .mockResolvedValueOnce({ unreadCount: 2, pollingIntervalSeconds: 10 })
    .mockRejectedValue(
      new ApiError({ source: 'API', httpStatus: 200, apiCode: 100502, message: '' }),
    );
  await mount(<InboxHeaderButton />);
  await act(async () => vi.advanceTimersByTimeAsync(60_000));
  expect(mocks.unreadSummary).toHaveBeenCalledTimes(2);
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

it('进入独立鉴权的业务页后，消息过期不丢失正在办理的内容，返回时重新鉴权', async () => {
  const receipt = { messageId: '30', receivedTime: '2026-09-01 12:00:00.123456' };
  const detail = {
    ...receipt,
    title: '待办提醒',
    content: '仅限有效消息',
    readStatus: true,
    level: 'NORMAL',
    resourceType: 'example',
    actionCode: 'view',
    resourceId: '42',
    actionPayload: 'assigned-task',
  };
  const view = lazy(async () => ({
    default: ({ resourceId, context, onBack }: extensions.DomainViewProps) => (
      <button type="button" onClick={onBack}>
        正在办理{resourceId} · {context?.actionPayload}
      </button>
    ),
  }));
  vi.spyOn(extensions, 'getDomainView').mockImplementation((key) =>
    key === 'message:example:view' ? view : undefined,
  );
  mocks.detail.mockResolvedValue(detail);
  client.setQueryData(inboxQueryKeys.detail(receipt.messageId, receipt.receivedTime), detail);
  const onTitleChange = vi.fn();
  await mount(
    <InboxDetailView
      receipt={receipt}
      active
      onBack={vi.fn()}
      tabKey="detail"
      onTitleChange={onTitleChange}
    />,
  );
  const button = [...container.querySelectorAll('button')].find(
    (item) => item.textContent === '查看业务',
  );
  expect(button).toBeDefined();
  await act(async () => button!.click());
  mocks.detail.mockRejectedValue(new ApiError({ source: 'HTTP', httpStatus: 403, message: '' }));
  await act(async () => {
    await client.invalidateQueries({ queryKey: inboxQueryKeys.all });
  });
  expect(mocks.detail).toHaveBeenCalledTimes(1);
  expect(container.textContent).toContain('正在办理42 · assigned-task');
  await act(async () => container.querySelector('button')!.click());
  await vi.waitFor(() => expect(container.textContent).toContain('加载失败'));
  expect(container.textContent).not.toContain('仅限有效消息');
  expect(onTitleChange).toHaveBeenLastCalledWith('detail', '消息详情');
});

it.each([true, false])('首次已读状态 %s 时，手动标记未读后刷新不会再自动已读', async (initial) => {
  const receipt = { messageId: '30', receivedTime: '2026-09-01 12:00:00.123456' };
  let readStatus = initial;
  mocks.detail.mockImplementation(async () => ({
    ...receipt,
    title: '提醒',
    level: 'NORMAL',
    readStatus,
  }));
  mocks.markRead.mockImplementation(async () => {
    readStatus = true;
  });
  mocks.markUnread.mockImplementation(async () => {
    readStatus = false;
  });
  await mount(<InboxDetailView receipt={receipt} active onBack={() => undefined} />, true);
  const action = (label: string) =>
    [...container.querySelectorAll('button')].find((button) => button.textContent === label);
  await vi.waitFor(() => expect(action('标记未读')).toBeTruthy());
  await act(async () => action('标记未读')!.click());
  await vi.waitFor(() => expect(action('标记已读')).toBeTruthy());
  expect(mocks.markUnread).toHaveBeenCalledExactlyOnceWith([receipt]);
  expect(mocks.markRead).toHaveBeenCalledTimes(initial ? 0 : 1);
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

it('预览内部切换不关闭，更多按当前分类导航，点外部收起且不拦截原操作', async () => {
  document.body.append(container);
  mocks.unreadSummary.mockResolvedValue({ unreadCount: 0, pollingIntervalSeconds: 0 });
  mocks.list.mockResolvedValue({ records: [], hasMore: false });
  const outside = vi.fn();
  await mount(
    <>
      <InboxHeaderButton />
      <button id="outside" onClick={outside}>
        外部操作
      </button>
    </>,
  );
  const trigger = container.querySelector<HTMLButtonElement>('[aria-label="消息通知"]')!;
  const press = async (element: HTMLElement) => {
    await act(async () => {
      element.dispatchEvent(new MouseEvent('pointerdown', { bubbles: true }));
      element.click();
    });
  };
  await press(trigger);
  expect(container.querySelector('[aria-label="关闭消息预览"]')).toBeNull();
  const task = Array.from(container.querySelectorAll<HTMLElement>('[role="tab"]')).find(
    (tab) => tab.textContent === '任务',
  )!;
  await press(task);
  expect(trigger.getAttribute('aria-expanded')).toBe('true');
  expect(container.textContent).not.toContain('查看任务中心');
  await press(container.querySelector<HTMLButtonElement>('.sm-inbox-preview-more')!);
  expect(openInboxCenter).toHaveBeenCalledWith('tasks', undefined);
  expect(trigger.getAttribute('aria-expanded')).toBe('false');
  await press(trigger);
  await press(container.querySelector<HTMLElement>('#outside')!);
  expect(trigger.getAttribute('aria-expanded')).toBe('false');
  expect(outside).toHaveBeenCalledOnce();
  await press(trigger);
  await press(trigger);
  expect(trigger.getAttribute('aria-expanded')).toBe('false');
});

it('切换窗口保留预览，焦点进入抽屉外的内嵌页时收起预览', async () => {
  document.body.append(container);
  mocks.unreadSummary.mockResolvedValue({ unreadCount: 0, pollingIntervalSeconds: 0 });
  mocks.list.mockResolvedValue({ records: [], hasMore: false });
  await mount(
    <>
      <InboxHeaderButton />
      <iframe title="工作台内嵌页" />
    </>,
  );
  const trigger = container.querySelector<HTMLButtonElement>('[aria-label="消息通知"]')!;
  await act(async () => trigger.click());
  await act(async () => {
    window.dispatchEvent(new FocusEvent('blur'));
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(trigger.getAttribute('aria-expanded')).toBe('true');
  const frame = container.querySelector('iframe')!;
  await act(async () => {
    window.dispatchEvent(new FocusEvent('blur'));
    frame.focus();
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(document.activeElement).toBe(frame);
  expect(trigger.getAttribute('aria-expanded')).toBe('false');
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
  expect(container.querySelector('time')?.textContent).toBe('2026-09-01 12:00');
  expect(container.querySelector('.sm-inbox-preview-summary')?.textContent).toBe(record.summary);
  await act(async () =>
    container.querySelector<HTMLButtonElement>('.sm-inbox-preview-item')!.click(),
  );
  expect(openInboxCenter).toHaveBeenCalledWith('messages', {
    messageId: record.messageId,
    receivedTime: record.receivedTime,
  });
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

it('扩展任务包含未提交内容时切换分类、外部导航和关闭消息中心均可取消', async () => {
  const TestTask = lazy(async () => ({
    default: ({ onDirtyChange, context }: extensions.DomainViewProps) => (
      <button
        type="button"
        data-list-revision={context?.listRevision}
        onClick={() => onDirtyChange?.(true)}
      >
        输入意见
      </button>
    ),
  }));
  vi.spyOn(extensions, 'getDomainView').mockImplementation((key) =>
    key === 'inbox.tasks' ? TestTask : undefined,
  );
  useHeaderTabsStore.setState({ activeKey: 'builtin:inbox' });
  mocks.unreadSummary.mockResolvedValue({ unreadCount: 0, pollingIntervalSeconds: 0 });
  mocks.list.mockResolvedValue({ records: [], hasMore: false });
  mocks.confirm.mockResolvedValue(false);
  await mount(<InboxCenter initialSection="tasks" />);
  const click = async (text: string) => {
    const button = [...container.querySelectorAll('button')].find(
      (item) => item.textContent === text,
    );
    expect(button).toBeDefined();
    await act(async () => button!.click());
  };
  await click('输入意见');
  expect(container.querySelector('[data-list-revision]')?.getAttribute('data-list-revision')).toBe(
    '1',
  );
  await click('待处理');
  await click('消息');
  await mount(<InboxCenter initialSection="tasks" navigationRevision={1} />);
  await mount(<InboxCenter initialSection="messages" navigationRevision={2} />);
  expect(container.querySelector('nav')?.getAttribute('aria-label')).toBe('任务分类');
  expect(container.querySelector('[data-list-revision]')?.getAttribute('data-list-revision')).toBe(
    '1',
  );
  expect(await useHeaderTabsStore.getState().inboxBeforeClose?.()).toBe(false);
  expect(mocks.confirm).toHaveBeenCalledTimes(5);
  mocks.confirm.mockResolvedValue(true);
  await click('待处理');
  expect(container.querySelector('[data-list-revision]')?.getAttribute('data-list-revision')).toBe(
    '2',
  );
  await click('已处理');
  expect(await useHeaderTabsStore.getState().inboxBeforeClose?.()).toBe(true);
  expect(mocks.confirm).toHaveBeenCalledTimes(6);
});

it('任务扩展加载失败由本页隔离，离开故障页先提示风险并可取消', async () => {
  const broken = lazy(async () => {
    throw new Error('模拟扩展加载失败');
  });
  vi.spyOn(console, 'error').mockImplementation(() => undefined);
  vi.spyOn(extensions, 'getDomainView').mockImplementation((key) =>
    key === 'inbox.tasks' ? broken : undefined,
  );
  useHeaderTabsStore.setState({ activeKey: 'builtin:inbox' });
  mocks.unreadSummary.mockResolvedValue({ unreadCount: 0, pollingIntervalSeconds: 0 });
  mocks.list.mockResolvedValue({ records: [], hasMore: false });
  mocks.confirm.mockResolvedValue(false);
  await mount(<InboxCenter initialSection="tasks" />);
  expect(container.textContent).toContain('未保存内容可能无法恢复');
  expect(container.textContent).not.toContain('模拟扩展加载失败');
  expect(await useHeaderTabsStore.getState().inboxBeforeClose?.()).toBe(false);
  expect(mocks.confirm).toHaveBeenLastCalledWith(
    expect.objectContaining({ title: '关闭故障页面' }),
  );
  mocks.confirm.mockResolvedValue(true);
  const messages = [...container.querySelectorAll('button')].find(
    (button) => button.textContent === '消息',
  )!;
  await act(async () => messages.click());
  expect(container.querySelector('nav')?.getAttribute('aria-label')).toBe('消息分类');
  expect(await useHeaderTabsStore.getState().inboxBeforeClose?.()).toBe(true);
  expect(mocks.confirm).toHaveBeenCalledTimes(2);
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

function messageButton(label: string) {
  return [...container.querySelectorAll('button')].find(
    (element) => element.textContent?.replace(/\s/g, '') === label,
  )!;
}

it('切到详情后取消隐藏列表的旧请求，已读回写只删完整键命中的记录且不延长快照有效期', async () => {
  const queryKey = inboxQueryKeys.list({}, true);
  const receipt = { messageId: '1', receivedTime: '2026-09-01 12:00:00.123456' };
  const another = { ...receipt, receivedTime: '2026-09-01 12:00:00.123455' };
  const data = {
    pages: [{ records: [receipt, another], hasMore: false }],
    pageParams: [undefined],
  };
  const updatedAt = Date.now() - 10_000;
  client.setQueryData(queryKey, data, { updatedAt });
  let release!: () => void;
  const oldRequest = client.fetchQuery({
    queryKey,
    queryFn: () =>
      new Promise((resolve) => {
        release = () => resolve(data);
      }),
  });
  expect(client.getQueryState(queryKey)?.fetchStatus).toBe('fetching');
  await refreshInboxAfterRead(client, [receipt]);
  expect(client.getQueryState(queryKey)?.fetchStatus).toBe('idle');
  release();
  await oldRequest;
  expect(client.getQueryState(queryKey)?.dataUpdatedAt).toBe(updatedAt);
  expect(client.getQueryData(queryKey)).toEqual({
    pages: [{ records: [another], hasMore: false }],
    pageParams: [undefined],
  });
});

it('默认空列表可切换近一年未读，保持当前业务分类和未读条件', async () => {
  useHeaderTabsStore.setState({ activeKey: 'builtin:inbox' });
  mocks.unreadSummary.mockResolvedValue({
    unreadCount: 1,
    businessUnreadCount: 1,
    pollingIntervalSeconds: 0,
  });
  mocks.list.mockResolvedValue({ records: [], hasMore: false });
  await mount(<InboxCenter initialSection="messages" />);
  await vi.waitFor(() =>
    expect(container.querySelector('nav')?.textContent).toContain('业务通知1'),
  );
  await act(async () => messageButton('业务通知1').click());
  await vi.waitFor(() => expect(container.textContent).toContain('本月暂无未读消息'));
  await act(async () => messageButton('查看近一年未读').click());
  expect(mocks.list).toHaveBeenLastCalledWith({
    audienceType: 'USERS',
    pageSize: 20,
    filters: JSON.stringify([
      { field: 'readStatus', type: 'boolean', operator: 'IN', values: [false] },
    ]),
  });
});

it(
  '已读按完整键更新三页未读缓存并清除选择，刷新中追加不能覆盖服务器新结果',
  { timeout: 15_000 },
  async () => {
    vi.useFakeTimers();
    useHeaderTabsStore.setState({ activeKey: 'builtin:inbox' });
    const time = '2026-09-01 12:00:00.123456';
    const items = Array.from({ length: 62 }, (_, index) => ({
      messageId: String(62 - index),
      receivedTime: time,
      title: `业务通知-${index}`,
      summary: '通知摘要',
      senderName: '系统通知',
      level: 'NORMAL',
      readStatus: false,
    }));
    let read = false;
    let resume: (() => void) | undefined;
    const wait = new Promise<void>((resolve) => {
      resume = resolve;
    });
    mocks.list.mockImplementation(async ({ cursorMessageId }) => {
      if (read && !cursorMessageId) await wait;
      const available = items.filter(
        (item, index) =>
          (index > 0 || !read) &&
          (!cursorMessageId || Number(item.messageId) < Number(cursorMessageId)),
      );
      const records = available.slice(0, 20);
      return {
        records,
        hasMore: available.length > records.length,
        nextCursorTime: time,
        nextCursorMessageId: records.at(-1)?.messageId,
      };
    });
    mocks.unreadSummary.mockResolvedValue({ unreadCount: 62, pollingIntervalSeconds: 0 });
    mocks.detail.mockImplementation(async () => ({
      ...items[0],
      content: '通知内容',
      readStatus: read,
    }));
    mocks.markRead.mockImplementation(async () => {
      read = true;
    });
    await mount(<InboxCenter initialSection="messages" />);
    const loaded = async (count: number) => {
      await act(async () => vi.advanceTimersByTimeAsync(40));
      expect(container.querySelectorAll('.sm-inbox-title-link')).toHaveLength(count);
    };
    await loaded(20);
    for (const count of [40, 60]) {
      await act(async () => messageButton('加载更多').click());
      await loaded(count);
    }
    await act(async () =>
      container
        .querySelector<HTMLInputElement>('tbody tr.ant-table-row input[type="checkbox"]')!
        .click(),
    );
    expect(container.textContent).toContain('已选 1 条');
    await act(async () => messageButton('业务通知-0').click());
    await act(async () => vi.advanceTimersByTimeAsync(40));
    await loaded(59);
    const key = { messageId: '62', receivedTime: time };
    expect(mocks.detail).toHaveBeenNthCalledWith(1, key);
    expect(mocks.markRead).toHaveBeenCalledExactlyOnceWith([key]);
    await act(async () => messageButton('返回列表').click());
    expect(container.textContent).not.toContain('已选');
    expect(mocks.list).toHaveBeenCalledTimes(3);
    await act(async () => messageButton('刷新').click());
    await act(async () => vi.advanceTimersByTimeAsync(40));
    expect(messageButton('加载更多').disabled).toBe(true);
    await act(async () => messageButton('加载更多').click());
    expect(mocks.list).toHaveBeenCalledTimes(4);
    await act(async () => resume!());
    await loaded(60);
    await act(async () => messageButton('加载更多').click());
    await loaded(61);
    const titles = [...container.querySelectorAll('.sm-inbox-title-link')].map(
      (item) => item.textContent,
    );
    expect(titles).toEqual(items.slice(1).map((item) => item.title));
  },
);
