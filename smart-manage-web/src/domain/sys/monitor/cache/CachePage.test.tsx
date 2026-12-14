// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { ApiError } from '@/api/ApiError';
import ApplicationHome from '@/pages/workbench/ApplicationHome';
import CachePage from './CachePage';

const mocks = vi.hoisted(() => ({
  overview: vi.fn(async () => ({ instanceId: 'current-node', caches: [] })),
  runtime: vi.fn(async () => ({ available: true, version: '7.2' })),
  home: vi.fn(async () => ({})),
}));
vi.mock('./api', () => ({ cacheApi: mocks }));
vi.mock('../home/api', () => ({ monitorOverviewApi: mocks.home }));
vi.mock('@/domain/common/home/QuickLaunchCard', () => ({ default: () => null }));
vi.mock('@/domain/common/registry/applicationHomes.gen', async () => ({
  applicationHomes: [
    { appNumber: 'monitor', component: (await import('../home/MonitorHome')).default },
  ],
}));

let client: QueryClient;
let container: HTMLDivElement;
let root: Root;
beforeEach(() => {
  vi.clearAllMocks();
  vi.useFakeTimers();
  installJsdomBrowserStubs();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
});
afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  container.remove();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  vi.useRealTimers();
});

async function tick(milliseconds = 0) {
  await act(async () => {
    await vi.advanceTimersByTimeAsync(milliseconds);
  });
}

async function activate(tab: 'home' | 'cache' | 'other') {
  await act(async () =>
    root.render(
      <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
        <QueryClientProvider client={client}>
          <ApplicationHome appNumber="monitor" active={tab === 'home'} />
          <CachePage
            appNumber="monitor"
            componentKey="cache"
            tabKey="cache"
            title="缓存状态"
            active={tab === 'cache'}
          />
        </QueryClientProvider>
      </ConfigProvider>,
    ),
  );
  await tick();
}

async function click(label: string) {
  const button = [...container.querySelectorAll('button')].find(
    (item) => item.textContent?.replace(/\s/g, '') === label,
  )!;
  await act(async () => button.click());
  await tick();
}

it('首页与缓存状态仅在各自激活时轮询，用户关闭自动刷新后仍可手动刷新', async () => {
  const requests = () =>
    [mocks.home, mocks.overview, mocks.runtime].map((request) => request.mock.calls.length);
  await activate('home');
  await tick(10000);
  expect(requests()).toEqual([2, 0, 0]);
  await activate('cache');
  await tick(10000);
  expect(requests()).toEqual([2, 2, 2]);
  await activate('other');
  await tick(60000);
  expect(requests()).toEqual([2, 2, 2]);
  await activate('home');
  await tick(10000);
  expect(requests()).toEqual([4, 2, 2]);
  await activate('cache');
  await tick(10000);
  expect(requests()).toEqual([4, 4, 4]);
  await act(async () => container.querySelector<HTMLButtonElement>('[role="switch"]')!.click());
  await activate('other');
  await activate('cache');
  expect(container.querySelector('[role="switch"]')?.getAttribute('aria-checked')).toBe('false');
  const counts = requests();
  await tick(30000);
  expect(requests()).toEqual(counts);
  await click('刷新');
  expect(requests()).toEqual(counts.map((count, index) => (index === 0 ? count : count + 1)));
});

it.each([
  ['overview', 403],
  ['runtime', 404],
] as const)('%s 资源不可用后阻断旧快照，重试两项查询并恢复', async (source, httpStatus) => {
  await activate('cache');
  const body = container.querySelector<HTMLElement>('.sm-edit-body')!;
  expect(body.textContent).toContain('current-node');
  expect(body.hidden).toBe(false);
  mocks[source].mockRejectedValueOnce(
    new ApiError({ source: 'HTTP', httpStatus, message: '不可访问' }),
  );
  await click('刷新');
  expect(body.hidden).toBe(true);
  expect(container.textContent).toContain('加载失败');
  const peer = source === 'runtime' ? 'overview' : 'runtime';
  await tick(10000);
  expect(mocks[source]).toHaveBeenCalledTimes(2);
  expect(mocks[peer]).toHaveBeenCalledTimes(3);
  await click('重试');
  expect(mocks[source]).toHaveBeenCalledTimes(3);
  expect(mocks[peer]).toHaveBeenCalledTimes(4);
  expect(body.hidden).toBe(false);
  mocks[source].mockRejectedValueOnce(new Error('网络中断'));
  await click('刷新');
  expect(body.hidden).toBe(false);
  expect(body.textContent).toContain('current-node');
});
