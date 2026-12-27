// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import request from '@/api/request';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import CurrentLoginLogModal from './CurrentLoginLogModal';
import CurrentOperateLogModal from './CurrentOperateLogModal';

let client: QueryClient;
let root: ReturnType<typeof createRoot>;

beforeEach(() => {
  installJsdomBrowserStubs();
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  root = createRoot(document.createElement('div'));
});

afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

function logPage(pageNum: number) {
  const record = {
    id: String(pageNum),
    createTime: '2026-01-10 10:00:00',
    eventType: 'LOGIN_SUCCESS',
    bizName: '修改资料',
    success: true,
    ip: `192.0.2.${pageNum}`,
  };
  return { data: { data: { pageNum, pageSize: 10, total: 11, records: [record] } } };
}

const settle = () =>
  act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });

it.each([
  ['登录', CurrentLoginLogModal],
  ['操作', CurrentOperateLogModal],
] as const)(
  '本人%s日志翻页不把旧记录显示在新页，拒绝读取时隐藏缓存并允许重试',
  async (_name, LogModal) => {
    let loadSecond!: (response: ReturnType<typeof logPage>) => void;
    const post = vi
      .spyOn(request, 'post')
      .mockResolvedValueOnce(logPage(1))
      .mockImplementationOnce(
        () =>
          new Promise((resolve) => {
            loadSecond = resolve;
          }),
      )
      .mockRejectedValueOnce(new ApiError({ source: 'HTTP', httpStatus: 403, message: '禁止访问' }))
      .mockResolvedValueOnce(logPage(2));
    await act(async () => {
      root.render(
        <QueryClientProvider client={client}>
          <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
            <LogModal open onClose={vi.fn()} />
          </ConfigProvider>
        </QueryClientProvider>,
      );
    });
    await settle();
    expect(document.body.textContent).toContain('192.0.2.1');
    await act(async () =>
      document.querySelector<HTMLElement>('.ant-pagination-item-2 [role="button"]')!.click(),
    );
    expect(post).toHaveBeenCalledTimes(2);
    expect(document.body.textContent).not.toContain('192.0.2.1');
    await act(async () => loadSecond(logPage(2)));
    await settle();
    expect(document.body.textContent).toContain('192.0.2.2');
    await act(async () => {
      await client.invalidateQueries();
    });
    await settle();
    expect(document.body.textContent).not.toContain('192.0.2.2');
    const retry = [...document.querySelectorAll('button')].find(
      (button) => button.textContent?.replace(/\s/g, '') === '重试',
    );
    await act(async () => retry!.click());
    await settle();
    expect(document.body.textContent).toContain('192.0.2.2');
  },
);
