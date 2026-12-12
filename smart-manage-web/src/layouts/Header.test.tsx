// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { expect, it, vi } from 'vitest';
import { activeUiConfigQueryKey } from '@/api/uiConfig';
import { useUserStore } from '@/stores/user';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import Header from './Header';

vi.mock('./HeaderTabs', () => ({ default: () => null }));
vi.mock('./PersonalSettingsModal', () => ({ default: () => null }));
vi.mock('@/domain/sys/message/inbox/InboxHeaderButton', () => ({ default: () => null }));

it('组织搜索和切换树节点清除旧选择，按完整名称路径筛选组织及其下级', async () => {
  installJsdomBrowserStubs();
  useUserStore.getState().setUserInfo({
    id: 'user',
    name: '测试用户',
    username: 'user',
    administrator: false,
    avatar: '',
    themeColor: '',
    currentOrgId: '0',
    assignments: ['集团/研发', '集团/研发二部', '集团/研发/测试'].map((orgNamePath, index) => ({
      id: String(index),
      orgNamePath,
      org: { id: String(index), name: orgNamePath.split('/').at(-1)!, number: String(index) },
      isPrimary: index === 0,
      isOrgLeader: false,
    })),
  });
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  client.setQueryData(activeUiConfigQueryKey, {});
  const container = document.createElement('div');
  document.body.append(container);
  const root = createRoot(container);
  const click = (selector: string) =>
    act(async () => document.querySelector<HTMLElement>(selector)!.click());
  const confirm = () =>
    [...document.querySelectorAll('button')].find(
      (button) => button.textContent?.replace(/\s/g, '') === '确定',
    )!;
  try {
    await act(async () =>
      root.render(
        <QueryClientProvider client={client}>
          <Header />
        </QueryClientProvider>,
      ),
    );
    await click('button[aria-label="打开用户菜单"]');
    await click('button[aria-label="切换组织"]');
    await click('tr[data-row-key="1"]');
    expect(confirm().disabled).toBe(false);
    const search = document.querySelector<HTMLInputElement>('input[placeholder="搜索组织"]')!;
    const enter = (value: string) =>
      act(async () => {
        Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
          search,
          value,
        );
        search.dispatchEvent(new Event('input', { bubbles: true }));
      });
    await enter('测试');
    expect(document.querySelector('tr[data-row-key="1"]')).toBeNull();
    expect(confirm().disabled).toBe(true);
    await enter('');
    await click('tr[data-row-key="1"]');
    await click('.sm-organization-tree [title="研发"]');
    expect(confirm().disabled).toBe(true);
    expect(document.querySelector('tr[data-row-key="1"]')).toBeNull();
    expect(document.querySelector('tr[data-row-key="0"]')).not.toBeNull();
    expect(document.querySelector('tr[data-row-key="2"]')).not.toBeNull();
  } finally {
    await act(async () => root.unmount());
    client.clear();
    container.remove();
    useUserStore.getState().clearUser();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  }
});
