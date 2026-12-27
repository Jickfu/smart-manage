// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { afterEach, expect, it, vi } from 'vitest';
import { useUserStore } from '@/stores/user';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { weakPasswordApi } from './api';
import { weakPasswordAccess } from './permissions';
import WeakPasswordListPage from './WeakPasswordListPage';

vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ success: vi.fn(), fromError: vi.fn() }),
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));

afterEach(() => {
  useUserStore.getState().clearUser();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

it('保留首尾空格，保存后列表仍在刷新时可以继续新增和取消', async () => {
  installJsdomBrowserStubs();
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  client.setQueryData(['current-user-permissions', weakPasswordAccess.prefix], ['*']);
  const entry = { id: '123', version: 1, word: ' demo  word ', description: '' };
  vi.spyOn(weakPasswordApi, 'listPage')
    .mockResolvedValueOnce({ records: [entry], total: 1, pageNum: 1, pageSize: 20 })
    .mockReturnValueOnce(new Promise(() => {}));
  vi.spyOn(weakPasswordApi, 'detail').mockResolvedValue(entry);
  vi.spyOn(weakPasswordApi, 'save').mockResolvedValue(entry.id);
  useUserStore.getState().setUserInfo({
    id: '1',
    username: 'administrator',
    administrator: true,
    name: '管理员',
    avatar: '',
    assignments: [],
    themeColor: '',
  });
  const host = document.createElement('div');
  document.body.append(host);
  const root = createRoot(host);
  const button = (label: string) =>
    [...document.querySelectorAll('button')].find(
      (item) => item.textContent?.replace(/\s/g, '') === label,
    )!;
  const wordInput = () =>
    document.querySelector<HTMLInputElement>('[role=dialog] input[id$="_word"]');
  const flushQuery = () => act(async () => new Promise<void>((resolve) => setTimeout(resolve, 0)));
  try {
    await act(async () =>
      root.render(
        <QueryClientProvider client={client}>
          <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
            <WeakPasswordListPage
              appNumber="base"
              componentKey="sys/base/weak-password"
              tabKey="test"
              active
              title="弱口令管理"
            />
          </ConfigProvider>
        </QueryClientProvider>,
      ),
    );
    await vi.waitFor(async () => {
      await flushQuery();
      expect(host.textContent).toContain(JSON.stringify(entry.word));
    });
    await act(async () => host.querySelector<HTMLButtonElement>('button.sm-table-link')!.click());
    await vi.waitFor(async () => {
      await flushQuery();
      expect(wordInput()?.value).toBe(entry.word);
    });
    await act(async () => button('保存').click());
    expect(weakPasswordApi.save).toHaveBeenCalledWith(entry);
    expect(weakPasswordApi.listPage).toHaveBeenCalledTimes(2);
    await act(async () => button('新增').click());
    expect(wordInput()!.disabled).toBe(false);
    expect(button('取消').disabled).toBe(false);
    await act(async () => button('取消').click());
  } finally {
    await act(async () => root.unmount());
    client.clear();
    host.remove();
  }
});
