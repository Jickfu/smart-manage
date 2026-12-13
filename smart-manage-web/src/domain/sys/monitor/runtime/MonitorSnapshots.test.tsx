// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import SlowSqlMonitorPage from '../slowSql/SlowSqlMonitorPage';
import ThreadDiagnosticPage from '../thread/ThreadDiagnosticPage';
import RuntimeMonitorPage from './RuntimeMonitorPage';

const api = vi.hoisted(() => ({
  instances: vi.fn(),
  topology: vi.fn(),
  history: vi.fn(),
  hostSnapshot: vi.fn(),
  instanceSnapshot: vi.fn(),
  list: vi.fn(),
  hot: vi.fn(),
  detail: vi.fn(),
  snapshot: vi.fn(),
}));
vi.mock('./api', () => ({ runtimeMonitorApi: api }));
vi.mock('../slowSql/api', () => ({ slowSqlApi: api }));
vi.mock('../thread/api', () => ({ threadDiagnosticApi: api }));
vi.mock('@/domain/common/chart/SmChart', () => ({ default: () => null }));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));
vi.mock('@/domain/common/page/access/usePermissionAccess', () => ({
  usePermissionAccess: () => ({ can: () => true }),
}));

let client: QueryClient;
let container: HTMLDivElement;
let root: Root;
beforeEach(() => {
  installJsdomBrowserStubs();
  vi.useFakeTimers();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  api.instances.mockResolvedValue([
    { instanceId: 'node-1', hostId: 'host', current: true, online: true },
    { instanceId: 'node-2', hostId: 'host', current: false, online: true },
  ]);
});
afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  container.remove();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  vi.resetAllMocks();
  vi.useRealTimers();
});

async function tick(milliseconds = 10) {
  await act(async () => {
    await vi.advanceTimersByTimeAsync(milliseconds);
  });
}
async function mount(Page: typeof SlowSqlMonitorPage) {
  await act(async () =>
    root.render(
      <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
        <QueryClientProvider client={client}>
          <Page title="监控" appNumber="monitor" tabKey="test" componentKey="test" active />
        </QueryClientProvider>
      </ConfigProvider>,
    ),
  );
  await tick();
  await tick();
}
function button(label: string) {
  return [...container.querySelectorAll('button')].find(
    (element) => element.textContent?.replace(/\s/g, '') === label,
  )!;
}
async function click(element: HTMLElement) {
  await act(async () => element.click());
  await tick();
}

it('慢 SQL 对全部匹配记录排序再分页，保留唯一的卡片分页栏', async () => {
  api.snapshot.mockResolvedValue({
    instanceId: 'node-1',
    thresholdMs: 100,
    records: Array.from({ length: 21 }, (_, index) => ({
      id: String(index + 1),
      sql: 'SQL-' + (index + 1),
      executeCount: index + 1,
      executeMillisMax: 200 - index,
      executeMillisAverage: 45,
      executeSuccessCount: 301,
      executeMillisTotal: 501,
      inTransactionCount: 101,
    })),
  });
  await mount(SlowSqlMonitorPage);
  expect(container.querySelectorAll('.ant-pagination')).toHaveLength(1);
  const column = [...container.querySelectorAll('th')].find(
    (item) => item.textContent === '执行次数',
  )!;
  await click(column);
  await click(column);
  const rows = container.querySelectorAll('tr[data-row-key]');
  expect(rows).toHaveLength(20);
  expect(rows[0]!.getAttribute('data-row-key')).toBe('21');
  for (const number of ['301', '501', '101']) expect(rows[0]!.textContent).toContain(number);
});

it('采集期间锁定实例，刷新退出快照并清空堆栈，实时详情拒绝后可重试', async () => {
  const result = (name: string) => ({
    instanceId: 'node-1',
    threads: [{ id: 1, name, state: 'RUNNABLE', stackTrace: [name + '调用栈'] }],
  });
  api.list.mockResolvedValueOnce(result('初始')).mockResolvedValue(result('最新'));
  let finish!: (value: ReturnType<typeof result>) => void;
  api.hot.mockReturnValue(
    new Promise((resolve) => {
      finish = resolve;
    }),
  );
  await mount(ThreadDiagnosticPage);
  await click(button('采集热点'));
  const instance = container.querySelector<HTMLInputElement>(
    '.sm-thread-diagnostic-instance input',
  )!;
  expect(instance.disabled).toBe(true);
  expect(button('刷新列表').disabled).toBe(true);
  await act(async () => finish(result('热点')));
  await tick();
  expect(instance.disabled).toBe(false);
  expect(container.textContent).toContain('热点调用栈');
  expect(api.detail).not.toHaveBeenCalled();
  await click(button('刷新列表'));
  expect(container.textContent).toContain('最新');
  expect(container.textContent).not.toContain('热点调用栈');
  api.detail
    .mockRejectedValueOnce(new ApiError({ source: 'HTTP', httpStatus: 404, message: '线程已结束' }))
    .mockResolvedValue(result('实时'));
  await click(container.querySelector<HTMLElement>('tr[data-row-key]')!);
  expect(button('复制').disabled).toBe(true);
  await click(button('重试'));
  expect(container.textContent).toContain('实时调用栈');
});

it('主机快照被拒时隐藏缓存并暂停轮询，手动恢复后继续轮询', async () => {
  api.topology.mockResolvedValue([]);
  api.history.mockResolvedValue([]);
  api.instanceSnapshot.mockResolvedValue({ status: 'UNAVAILABLE' });
  api.hostSnapshot.mockResolvedValue({
    status: 'AVAILABLE',
    snapshot: {
      filesystemsAvailable: true,
      filesystems: [{ name: '数据', mount: '/volume', used: 10, total: 100, available: 90 }],
    },
  });
  await mount(RuntimeMonitorPage);
  expect(container.textContent).toContain('/volume');
  api.hostSnapshot.mockRejectedValueOnce(
    new ApiError({ source: 'HTTP', httpStatus: 403, message: '不可访问' }),
  );
  await tick(10000);
  expect(container.textContent).not.toContain('/volume');
  expect(container.textContent).toContain('主机快照加载失败');
  await tick(10000);
  expect(api.hostSnapshot).toHaveBeenCalledTimes(2);
  await click(button('重试'));
  expect(container.textContent).toContain('/volume');
  await tick(10000);
  expect(api.hostSnapshot).toHaveBeenCalledTimes(4);
});
