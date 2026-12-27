// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { expect, it, vi } from 'vitest';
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
