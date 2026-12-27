// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { ApiError } from '@/api/ApiError';
import { createListTabKey } from '@/domain/common/page/tab/tabKeys';
import { componentRegistry } from '@/domain/common/registry/componentRegistry';
import { menuQueryKeys } from '@/domain/sys/base/menu/queryKeys';
import ApplicationHome from '@/pages/workbench/ApplicationHome';
import { RETAINED_PAGE_LIMIT, useWorkbenchStore } from '@/stores/workbench';
import type { MonitorOverview } from '../home/types';
import { runtimeMonitorAccess } from '../runtime/permissions';
import CachePage from './CachePage';
import { cacheAccess } from './permissions';
import type { ManagedCache } from './types';

const mocks = vi.hoisted(() => ({
  overview: vi.fn(async () => ({ instanceId: 'current-node', caches: [] as ManagedCache[] })),
  runtime: vi.fn(async () => ({ available: true, version: '7.2', hitRate: null as number | null })),
  home: vi.fn(
    async (): Promise<MonitorOverview> => ({
      hostTelemetryAvailable: 0,
      hostTotal: 0,
      applicationOnline: 0,
      applicationTotal: 0,
      databaseHealth: 'UNKNOWN',
      redisHealth: 'UNKNOWN',
      pendingCount: 0,
      firingCount: 0,
      criticalCount: 0,
      currentAbnormal: [],
      topology: [],
    }),
  ),
}));
vi.mock('./api', () => ({ cacheApi: mocks }));
vi.mock('../home/api', () => ({ monitorOverviewApi: mocks.home }));
vi.mock('@/domain/common/home/QuickLaunchCard', () => ({ default: () => null }));
vi.mock('@/domain/common/registry/applicationHomes.gen', async () => ({
  applicationHomes: [
    { appNumber: 'monitor', component: (await import('../home/MonitorHome')).default },
  ],
}));

const managementComponent = 'sys/monitor/cache-management';
const managementKey = createListTabKey(managementComponent);
const menuKey = menuQueryKeys.userByApp('monitor');
const permissionKey = ['current-user-permissions', cacheAccess.prefix];
const menuEntry = {
  level: 1,
  number: 'cache',
  targetType: 'INTERNAL_PAGE',
  component: managementComponent,
};
const unavailable: ManagedCache = {
  name: 'sys:base:example',
  type: 'REMOTE',
  displayName: '测试缓存',
  description: '尚无统计',
  state: 'UNAVAILABLE',
  expireSeconds: 60,
  currentNodeOnly: true,
  statisticsAvailable: false,
  getCount: 0,
  hitCount: 0,
  missCount: 0,
  failCount: 0,
  hitRate: 0,
  qps: 0,
  averageGetTime: 0,
};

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
  client.setQueryData(
    ['current-user-permissions', runtimeMonitorAccess.prefix],
    [runtimeMonitorAccess.permissions.view],
  );
});
afterEach(async () => {
  await act(async () => root.unmount());
  useWorkbenchStore.setState(useWorkbenchStore.getInitialState(), true);
  delete componentRegistry[managementComponent];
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

function prepareManagement() {
  componentRegistry[managementComponent] = {
    featureKey: 'sys/monitor/cache',
    title: '缓存管理',
    pageType: 'CUSTOM',
    menuEntry: true,
    component: () => null,
  };
  useWorkbenchStore.getState().initWorkspace('monitor', {
    id: '1',
    number: 'monitor',
    name: '系统监控',
    domainNumber: 'sys',
    icon: 'app',
    iconColor: '',
    seq: 1,
    description: '',
  });
  client.setQueryData(menuKey, { routes: [menuEntry] });
  client.setQueryData(permissionKey, [cacheAccess.permissions.list]);
  mocks.overview.mockResolvedValueOnce({
    instanceId: 'current-node',
    caches: [unavailable, { ...unavailable, name: 'other', displayName: '其他缓存' }],
  });
}

it('按授权菜单打开缓存管理，同一页签重复跳转也传入新的类别定位', async () => {
  prepareManagement();
  await activate('cache');
  const workspace = () => useWorkbenchStore.getState().workspaces.monitor!;
  const target = () => workspace().contentTabs.find((tab) => tab.key === managementKey)!;
  await click('测试缓存');
  expect(workspace().activeContentTabKey).toBe(managementKey);
  const first = target().context;
  expect(first).toEqual({ resourceKey: unavailable.name, revision: expect.any(String) });
  await click('测试缓存');
  expect(target().context?.revision).not.toBe(first?.revision);
  await click('其他缓存');
  expect(target().context?.resourceKey).toBe('other');
  expect(workspace().contentTabs.filter((tab) => tab.key === managementKey)).toHaveLength(1);
});

it('菜单仍可见但注册已禁止独立打开时不提供跨页入口', async () => {
  prepareManagement();
  componentRegistry[managementComponent]!.menuEntry = false;
  await activate('cache');
  expect(container.querySelector('.sm-cache-name-cell button')).toBeNull();
});

it('缺少授权菜单、目标不符或没有列表权限时，状态页保留名称但不提供管理入口', async () => {
  prepareManagement();
  client.setQueryData(menuKey, { routes: [] });
  await activate('cache');
  const cell = () => container.querySelector('.sm-cache-name-cell')!;
  expect(cell().textContent).toContain('测试缓存');
  expect(cell().querySelector('button')).toBeNull();
  client.setQueryData(menuKey, { routes: [{ ...menuEntry, component: 'other' }] });
  await tick();
  expect(cell().querySelector('button')).toBeNull();
  client.setQueryData(permissionKey, []);
  client.setQueryData(menuKey, { routes: [menuEntry] });
  await tick();
  expect(cell().querySelector('button')).toBeNull();
});

it('工作台已满时保留当前页，不写入管理页定位', async () => {
  prepareManagement();
  const store = useWorkbenchStore.getState();
  for (let index = 1; index < RETAINED_PAGE_LIMIT; index++) {
    store.addContentTab('monitor', { key: `other:${index}`, label: '其他', closable: true });
  }
  const activeKey = useWorkbenchStore.getState().workspaces.monitor!.activeContentTabKey;
  await activate('cache');
  await click('测试缓存');
  const current = useWorkbenchStore.getState();
  expect(current.capacityNotice?.type).toBe('limit');
  expect(current.workspaces.monitor!.activeContentTabKey).toBe(activeKey);
  expect(current.workspaces.monitor!.contentTabs.some((tab) => tab.key === managementKey)).toBe(
    false,
  );
});

it('Redis 尚无访问时不显示零命中率，实际零命中时显示 0.0%', async () => {
  await activate('cache');
  const redis = () => container.querySelector('.sm-cache-kpis')!.textContent;
  expect(redis()).toContain('累计命中率-');
  mocks.runtime.mockResolvedValueOnce({ available: true, version: '7.2', hitRate: 0 });
  await click('刷新');
  expect(redis()).toContain('累计命中率0.0%');
});

it('尚未创建和统计不可用的缓存不报告读取、失败或耗时，概览只汇总可用统计', async () => {
  mocks.overview.mockResolvedValueOnce({
    instanceId: 'current-node',
    caches: [unavailable, { ...unavailable, name: 'other', state: 'NOT_CREATED' }],
  });
  await activate('cache');
  expect(container.querySelector('.sm-cache-kpis-four')!.textContent).toContain('读取-');
  expect(container.querySelector('.sm-cache-period-note')!.textContent).toContain('统计不可用');
  const table = container.querySelector('.sm-cache-table-card')!;
  expect(table.textContent).not.toContain('0.00 QPS');
  expect(table.textContent).not.toContain('命中 0');
  for (const row of table.querySelectorAll('tbody tr[data-row-key]')) {
    expect(row.lastElementChild?.textContent).toBe('-');
  }
});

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
