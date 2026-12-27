// @vitest-environment jsdom
import { act } from 'react';
import { ConfigProvider } from 'antd';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { expect, it, vi } from 'vitest';
import { OperationType } from '@/domain/common/page/types';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { inboxAdminApi } from './api';
import { inboxBroadcastAccess } from './permissions';
import { inboxAdminQueryKeys } from './queryKeys';
import { hasUnsavedDraft } from './broadcastDraft';
import InboxMessageEditPage from './InboxMessageEditPage';

vi.mock('./api', () => ({ inboxAdminApi: { detail: vi.fn(), createNewData: vi.fn() } }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({}),
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));

it('新增页各取一次默认值，已发布的草稿保留本地内容并转为只读', { timeout: 15000 }, async () => {
  installJsdomBrowserStubs();
  const client = new QueryClient({ defaultOptions: { queries: { staleTime: Infinity } } });
  const key = inboxAdminQueryKeys.detail('saved');
  const draft = {
    id: 'saved',
    version: 1,
    status: 'DRAFT',
    title: '原标题',
    level: 'NORMAL',
    content: '正文',
    expireTime: '2030-01-01 00:00:00',
  };
  client.setQueryData(key, draft);
  client.setQueryData(['current-user-permissions', inboxBroadcastAccess.prefix], ['*']);
  vi.mocked(inboxAdminApi.createNewData)
    .mockResolvedValueOnce({ level: 'NORMAL', expireTime: '2030-01-01 00:00:00' })
    .mockResolvedValueOnce({ level: 'NORMAL', expireTime: '2030-01-02 00:00:00' });
  const container = document.createElement('div');
  document.body.append(container);
  const root = createRoot(container);
  const props = { appNumber: 'message', title: '消息发布', componentKey: 'inbox', active: true };
  const render = async (second: boolean) => {
    await act(async () =>
      root.render(
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          <QueryClientProvider client={client}>
            <section id="saved">
              <InboxMessageEditPage
                {...props}
                tabKey="saved"
                billId="saved"
                operationType={OperationType.EDIT}
              />
            </section>
            <section id="first">
              <InboxMessageEditPage
                {...props}
                tabKey="first"
                operationType={OperationType.ADDNEW}
              />
            </section>
            {second && (
              <section id="second">
                <InboxMessageEditPage
                  {...props}
                  tabKey="second"
                  operationType={OperationType.ADDNEW}
                />
              </section>
            )}
          </QueryClientProvider>
        </ConfigProvider>,
      ),
    );
    await act(async () => new Promise((resolve) => setTimeout(resolve, 0)));
  };
  try {
    await render(false);
    const saved = container.querySelector('#saved')!;
    const title = [...saved.querySelectorAll('input')].find((input) => input.value === '原标题')!;
    const hasSave = () =>
      [...saved.querySelectorAll('button')].some(
        (button) => button.textContent?.replace(/\s/g, '') === '保存',
      );
    expect(hasSave()).toBe(true);
    await act(async () => {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
        title,
        '草稿标题',
      );
      title.dispatchEvent(new Event('input', { bubbles: true }));
    });
    await render(true);
    expect(hasUnsavedDraft('saved')).toBe(true);
    expect(inboxAdminApi.createNewData).toHaveBeenCalledTimes(2);
    const inputValues = (selector: string) =>
      [...container.querySelectorAll<HTMLInputElement>(selector)].map((input) => input.value);
    expect(inputValues('#first input')).toContain('2030-01-01 00:00:00');
    expect(inputValues('#second input')).toContain('2030-01-02 00:00:00');
    await act(async () => {
      client.setQueryData(key, { ...draft, version: 2, status: 'PENDING' });
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
    expect(hasSave()).toBe(false);
    expect(saved.textContent).toContain('仅供复制');
    expect(inputValues('#saved input')).toContain('草稿标题');
  } finally {
    await act(async () => root.unmount());
    expect(hasUnsavedDraft('saved')).toBe(false);
    container.remove();
    client.clear();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  }
});
