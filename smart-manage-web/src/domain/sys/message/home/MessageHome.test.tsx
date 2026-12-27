// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { registerPageRegistrationModules } from '@/domain/common/registry/componentRegistry';
import { menuQueryKeys } from '@/domain/sys/base/menu/queryKeys';
import { useWorkbenchStore } from '@/stores/workbench';
import { useUserStore } from '@/stores/user';
import type { UserInfoVO } from '@/types/api';
import emailRegistration from '../email/pageRegistration';
import broadcastRegistration from '../inbox/pageRegistration';
import { recordAccess } from '../email/permissions';
import { inboxBroadcastAccess } from '../inbox/permissions';
import { messageHomeApi } from './api';
import MessageHome from './MessageHome';

vi.mock('@/domain/common/home/QuickLaunchCard', () => ({ default: () => null }));
vi.mock('@/domain/common/chart/SmChart', () => ({ default: () => null }));
vi.mock('./api', () => ({ messageHomeApi: { broadcast: vi.fn(), email: vi.fn() } }));
registerPageRegistrationModules([emailRegistration, broadcastRegistration]);

it('独立校验公告和邮件权限，按注册形态复用列表并应用新的首页定位条件', async () => {
  vi.useFakeTimers();
  installJsdomBrowserStubs();
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const container = document.createElement('div');
  const root = createRoot(container);
  const render = async (administrator: boolean) => {
    await act(async () => {
      useUserStore.getState().setUserInfo({ id: '17', administrator } as UserInfoVO);
      root.render(
        <QueryClientProvider client={client}>
          <MessageHome active />
        </QueryClientProvider>,
      );
    });
    await act(async () => vi.advanceTimersByTimeAsync(20));
  };
  const button = (label: string) =>
    Array.from(container.querySelectorAll('button')).find((item) =>
      item.textContent.includes(label),
    );
  const tabs = () => useWorkbenchStore.getState().workspaces.message!.contentTabs;
  try {
    useWorkbenchStore.getState().initWorkspace('message', {
      id: '18',
      number: 'message',
      name: '消息服务',
      domainNumber: 'sys',
      icon: 'app',
      iconColor: '',
      seq: 4,
      description: '',
    });
    client.setQueryData(menuQueryKeys.userByApp('message'), {
      routes: [
        {
          level: 1,
          number: 'email_record',
          targetType: 'INTERNAL_PAGE',
          component: 'sys/message/email-record',
        },
        {
          level: 1,
          number: 'inbox_broadcast',
          targetType: 'INTERNAL_PAGE',
          component: 'sys/message/inbox-broadcast',
        },
      ],
    });
    for (const access of [inboxBroadcastAccess, recordAccess]) {
      client.setQueryData(
        ['current-user-permissions', access.prefix],
        [access.permissions.listPage],
      );
    }
    vi.mocked(messageHomeApi.broadcast).mockResolvedValue({
      today: '2027-01-01',
      pending: 1,
      failed: 0,
      published: 5,
    });
    vi.mocked(messageHomeApi.email).mockResolvedValue({
      today: '2027-01-01',
      pending: 1,
      retryWait: 2,
      oldestWaitSeconds: 3,
      trends: [{ date: '2026-12-26', accepted: 10, failed: 2, unknown: 1 }],
    });
    await render(false);
    expect(messageHomeApi.email).not.toHaveBeenCalled();
    expect(button('待发送')).toBeUndefined();
    await act(async () => button('今日已发布')!.click());
    expect(tabs().at(-1)).toMatchObject({
      pageType: 'LIST',
      context: { status: 'PUBLISHED', publishDate: '2027-01-01' },
    });
    await render(true);
    await act(async () => button('最终失败')!.click());
    const previous = tabs().at(-1);
    expect(previous).toMatchObject({
      pageType: 'CUSTOM',
      context: { status: 'FAILED', begin: '2026-12-26', end: '2027-01-01' },
    });
    await act(async () => button('待发送')!.click());
    expect(tabs().filter((tab) => tab.componentKey === 'sys/message/email-record')).toHaveLength(1);
    const next = tabs().at(-1)?.context;
    expect(next?.status).toBe('PENDING');
    expect(next?.begin).toBeUndefined();
    expect(next?.revision).not.toEqual(previous?.context?.revision);
    await act(async () => button('结果未知')!.click());
    expect(tabs().at(-1)?.context).toMatchObject({
      status: 'UNKNOWN',
      begin: '2026-12-26',
      end: '2027-01-01',
    });
    const dataView = Array.from(container.querySelectorAll('label')).find(
      (item) => item.textContent === '数据表',
    );
    await act(async () => dataView!.click());
    const unknown = container.querySelector<HTMLButtonElement>(
      'button[aria-label="2026-12-26 结果未知 1"]',
    );
    await act(async () => unknown!.click());
    expect(tabs().at(-1)?.context).toMatchObject({
      status: 'UNKNOWN',
      begin: '2026-12-26',
      end: '2026-12-26',
    });
    await render(false);
    expect(container.textContent).not.toContain('邮件队列');
  } finally {
    await act(async () => root.unmount());
    client.clear();
    useWorkbenchStore.setState(useWorkbenchStore.getInitialState(), true);
    useUserStore.setState(useUserStore.getInitialState(), true);
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
    vi.useRealTimers();
  }
});

it('后台刷新失败保留成功数据和时间，邮件查询被拒时只撤下邮件概览与明细', async () => {
  vi.useFakeTimers();
  installJsdomBrowserStubs();
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const container = document.createElement('div');
  const root = createRoot(container);
  const refresh = async (label: string) => {
    const button = container.querySelector<HTMLButtonElement>(`button[aria-label="${label}"]`)!;
    expect(button.textContent).toBe('');
    await act(async () => button.click());
    await act(async () => vi.advanceTimersByTimeAsync(20));
  };
  try {
    useUserStore.getState().setUserInfo({ id: '17', administrator: true } as UserInfoVO);
    for (const access of [inboxBroadcastAccess, recordAccess]) {
      client.setQueryData(
        ['current-user-permissions', access.prefix],
        [access.permissions.listPage],
      );
    }
    vi.mocked(messageHomeApi.broadcast).mockResolvedValue({
      today: '2027-01-01',
      pending: 2,
      failed: 0,
      published: 3,
    });
    vi.mocked(messageHomeApi.email).mockResolvedValue({
      today: '2027-01-01',
      pending: 13,
      retryWait: 2,
      oldestWaitSeconds: 5,
      trends: [{ date: '2027-01-01', accepted: 3, failed: 0, unknown: 1 }],
    });
    await act(async () =>
      root.render(
        <QueryClientProvider client={client}>
          <MessageHome active />
        </QueryClientProvider>,
      ),
    );
    await act(async () => vi.advanceTimersByTimeAsync(20));
    vi.mocked(messageHomeApi.broadcast).mockRejectedValueOnce(new Error('offline'));
    vi.mocked(messageHomeApi.email).mockRejectedValueOnce(new Error('offline'));
    await refresh('刷新公告统计');
    await refresh('刷新邮件队列和投递趋势');
    expect(container.textContent?.match(/上次更新/g)).toHaveLength(2);
    expect(container.textContent).toContain('今日已发布');
    expect(container.textContent).toContain('13');
    expect(container.textContent).toContain('近 7 天邮件投递');
    expect(container.textContent).not.toContain('加载失败');
    vi.mocked(messageHomeApi.email).mockRejectedValueOnce(
      new ApiError({ source: 'HTTP', httpStatus: 403, message: '拒绝' }),
    );
    await refresh('刷新邮件队列和投递趋势');
    expect(container.textContent).toContain('邮件统计加载失败');
    expect(container.textContent).toContain('今日已发布');
    expect(container.textContent).not.toContain('待发送');
    expect(container.textContent).not.toContain('近 7 天邮件投递');
  } finally {
    await act(async () => root.unmount());
    client.clear();
    useUserStore.setState(useUserStore.getInitialState(), true);
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
    vi.useRealTimers();
  }
});
