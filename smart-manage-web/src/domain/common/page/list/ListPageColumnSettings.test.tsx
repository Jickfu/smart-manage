// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { afterAll, beforeAll, expect, it, vi } from 'vitest';
import { useUserStore } from '@/stores/user';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import ListPage from './ListPage';

const warning = vi.hoisted(() => vi.fn());
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ warning }),
}));

// 两种存储状态共用同一浏览器环境，避免前一次渲染仍在清理时重复包装 getComputedStyle。
beforeAll(() => {
  installJsdomBrowserStubs();
});
afterAll(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

it.each([true, false])('隐藏排序列后撤销服务端排序，浏览器允许保存设置 %s', async (writable) => {
  const client = new QueryClient();
  const container = document.createElement('div');
  document.body.append(container);
  const root = createRoot(container);
  const setItem = vi.fn(() => {
    if (!writable) throw new DOMException('无法保存', 'QuotaExceededError');
  });
  vi.stubGlobal('localStorage', { getItem: () => null, setItem });
  useUserStore.getState().setUserInfo({
    id: '9',
    administrator: false,
    username: 'test',
    name: '测试',
    themeColor: '',
    avatar: '',
    assignments: [],
  });
  const sort = vi.fn();
  try {
    await act(async () =>
      root.render(
        <QueryClientProvider client={client}>
          <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
            <ListPage
              title="用户"
              rowKey="id"
              columnSettingsKey="test/users"
              columns={[
                { title: '编码', dataIndex: 'id', width: 120 },
                { title: '名称', dataIndex: 'name' },
              ]}
              columnFeatures={{ id: { label: '编码', sorter: true } }}
              columnSort={{ field: 'id', order: 'DESC' }}
              onColumnSortChange={sort}
              dataSource={[{ id: '1', name: '示例' }]}
            />
          </ConfigProvider>
        </QueryClientProvider>,
      ),
    );
    await act(async () =>
      container.querySelector<HTMLButtonElement>('button[aria-label="列设置"]')!.click(),
    );
    await act(async () =>
      document.querySelector<HTMLInputElement>('input[aria-label="隐藏编码"]')!.click(),
    );
    expect(sort).not.toHaveBeenCalled();
    await act(async () =>
      document
        .querySelector<HTMLButtonElement>('.sm-app-modal-footer-content button:last-child')!
        .click(),
    );
    expect(sort).toHaveBeenCalledExactlyOnceWith(undefined);
    expect(container.querySelector('thead')?.textContent).not.toContain('编码');
    expect(setItem).toHaveBeenCalledWith(
      'smart-manage:list-columns:9:test/users',
      expect.any(String),
    );
    expect(warning).toHaveBeenCalledTimes(writable ? 0 : 1);
  } finally {
    await act(async () => root.unmount());
    useUserStore.getState().clearUser();
    client.clear();
    container.remove();
    warning.mockClear();
  }
});
