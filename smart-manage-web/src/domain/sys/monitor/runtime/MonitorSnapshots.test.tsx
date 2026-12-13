// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import MonitorAlertPage from '../alert/MonitorAlertPage';
import SlowSqlMonitorPage from '../slowSql/SlowSqlMonitorPage';
import ThreadDiagnosticPage from '../thread/ThreadDiagnosticPage';
import RuntimeMonitorPage from './RuntimeMonitorPage';

const api = vi.hoisted(() => ({
  rules: vi.fn(),
  incidents: vi.fn(),
  saveRule: vi.fn(),
  instances: vi.fn(),
  clear: vi.fn(),
  success: vi.fn(),
  warning: vi.fn(),
  confirm: vi.fn(),
  topology: vi.fn(),
  history: vi.fn(),
  hostSnapshot: vi.fn(),
  instanceSnapshot: vi.fn(),
  list: vi.fn(),
  hot: vi.fn(),
  detail: vi.fn(),
  snapshot: vi.fn(),
}));
vi.mock('../alert/api', () => ({ monitorAlertApi: api }));
vi.mock('@/domain/sys/base/user/refSelector/useUserRefSelector', () => ({
  useUserRefSelector: () => ({}),
}));
vi.mock('@/domain/common/component/RefSelector', () => ({ default: () => null }));
vi.mock('./api', () => ({ runtimeMonitorApi: api }));
vi.mock('../slowSql/api', () => ({ slowSqlApi: api }));
vi.mock('../thread/api', () => ({ threadDiagnosticApi: api }));
vi.mock('@/domain/common/chart/SmChart', () => ({ default: () => null }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ success: api.success, warning: api.warning }),
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => api.confirm,
}));
vi.mock('@/domain/common/page/access/usePermissionAccess', () => ({
  usePermissionAccess: (prefix: string) => ({
    can: (permission: string) => permission.startsWith(prefix + ':'),
  }),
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
async function mount(Page: typeof SlowSqlMonitorPage, active = true) {
  await act(async () =>
    root.render(
      <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
        <QueryClientProvider client={client}>
          <Page
            title="监控"
            appNumber="monitor"
            tabKey="test"
            componentKey="test"
            active={active}
          />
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

async function changeCurrentNode(online = true) {
  api.instances.mockResolvedValue([
    { instanceId: 'node-1', hostId: 'host', current: false, online },
    { instanceId: 'node-2', hostId: 'host', current: true, online: true },
  ]);
  await tick(10000);
  await tick();
}

it.each([
  { label: '慢 SQL', Page: SlowSqlMonitorPage, command: '清空统计', request: api.snapshot },
  { label: '线程诊断', Page: ThreadDiagnosticPage, command: '采集热点', request: api.list },
])(
  '$label 单节点查询失败时保留实例选择，重试成功后再放开命令',
  async ({ Page, command, request }) => {
    request
      .mockRejectedValueOnce(new ApiError({ source: 'NETWORK', message: '节点不可达' }))
      .mockResolvedValue({ instanceId: 'node-1', records: [], threads: [], thresholdMs: 1000 });
    await mount(Page);
    const selector = container.querySelector<HTMLInputElement>('[aria-label="在线实例"]')!;
    expect(selector).toBeTruthy();
    expect(selector.closest('[hidden],[inert]')).toBeNull();
    expect(button(command).disabled).toBe(true);
    await click(button('重试'));
    expect(request).toHaveBeenCalledTimes(2);
    expect(button(command).disabled).toBe(false);
  },
);

it('慢 SQL 清空绑定确认前的目标，轮询发现实例离线后不自动切换', async () => {
  api.snapshot.mockImplementation(async (instanceId: string) => ({
    instanceId,
    thresholdMs: 100,
    records: [],
  }));
  api.clear.mockImplementation(api.snapshot);
  await mount(SlowSqlMonitorPage);
  await click(button('清空统计'));
  const confirmation = api.confirm.mock.calls[0]![0];
  expect(confirmation.description).toContain('node-1');
  await changeCurrentNode();
  await act(async () => {
    await confirmation.onConfirm();
  });
  await tick();
  expect(api.clear).toHaveBeenCalledWith('node-1');
  expect(api.success).toHaveBeenCalledWith('SQL 统计已清空');
  expect(container.textContent).toContain('实例 node-1 的 Druid');
  await click(button('清空统计'));
  const pendingConfirmation = api.confirm.mock.calls[1]![0];
  await changeCurrentNode(false);
  await act(async () => {
    await pendingConfirmation.onConfirm();
  });
  expect(api.warning).toHaveBeenCalledOnce();
  expect(api.clear).toHaveBeenCalledOnce();
  expect(button('清空统计').disabled).toBe(true);
  expect(button('立即刷新').disabled).toBe(true);
  expect(container.textContent).not.toContain('实例 node-1 的 Druid');
  expect(api.snapshot).not.toHaveBeenCalledWith('node-2');
});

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
  await mount(ThreadDiagnosticPage, false);
  await mount(ThreadDiagnosticPage);
  expect(api.list).toHaveBeenCalledTimes(1);
  await act(async () => finish(result('热点')));
  await tick();
  expect(instance.disabled).toBe(false);
  await changeCurrentNode();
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

it.each(['主机', '实例'])('%s 快照被拒时只撤下对应数据，重试后恢复轮询', async (target) => {
  api.topology.mockResolvedValue([]);
  api.history.mockResolvedValue([]);
  api.instanceSnapshot.mockResolvedValue({
    status: 'AVAILABLE',
    snapshot: {
      instanceId: 'node-1',
      hostId: 'host',
      cpu: { processUsage: 0.3 },
      memory: {},
      dataSource: {},
      health: { status: 'UP' },
      runtime: { vmName: 'JVM-name' },
      threads: {},
      http: {},
    },
  });
  api.hostSnapshot.mockResolvedValue({
    status: 'AVAILABLE',
    snapshot: {
      hostId: 'host',
      os: { name: 'HostOS', version: '1' },
      cpu: { usage: 0.95 },
      memory: { collectorAvailable: true, total: 100, available: 30 },
      io: {},
      filesystemsAvailable: true,
      filesystems: [{ name: '数据', mount: '/volume', used: 10, total: 100, available: 90 }],
    },
  });
  await mount(RuntimeMonitorPage);
  expect(container.textContent).toContain('/volume');
  const query = target === '主机' ? api.hostSnapshot : api.instanceSnapshot;
  const hidden = target === '主机' ? ['主机 CPU', 'HostOS', '/volume'] : ['进程 CPU', 'JVM-name'];
  const visible = target === '主机' ? '进程 CPU' : '主机 CPU';
  query.mockRejectedValueOnce(
    new ApiError({ source: 'HTTP', httpStatus: 403, message: '不可访问' }),
  );
  await changeCurrentNode();
  expect(container.textContent).toContain(visible);
  expect(container.textContent).toContain(target + '快照加载失败');
  for (const value of hidden) expect(container.textContent).not.toContain(value);
  await tick(10000);
  expect(query).toHaveBeenCalledTimes(2);
  await click(button('重试'));
  for (const value of hidden) expect(container.textContent).toContain(value);
  expect(container.textContent).toContain('95%');
  await tick(10000);
  expect(query).toHaveBeenCalledTimes(4);
  expect(api.instanceSnapshot).not.toHaveBeenCalledWith('node-2');
});

it('告警事件按对象或摘要独立查询，事件被拒绝后移除旧记录，不影响规则表', async () => {
  api.rules.mockResolvedValue([]);
  api.incidents.mockResolvedValue({ records: [{ id: '1', summary: '旧事件' }], total: 1 });
  await mount(MonitorAlertPage);
  expect(container.textContent).toContain('旧事件');
  const input = container.querySelector<HTMLInputElement>(
    'input[placeholder="搜索对象 ID 或摘要"]',
  )!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
      input,
      '  node-a  ',
    );
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
  api.incidents.mockResolvedValue({ records: [{ id: '2', summary: '筛选事件' }], total: 1 });
  await act(async () => {
    input.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', bubbles: true }),
    );
  });
  await tick();
  expect(api.incidents).toHaveBeenLastCalledWith(
    expect.objectContaining({ pageNum: 1, keyword: 'node-a' }),
  );
  expect(container.textContent).toContain('筛选事件');
  api.incidents.mockRejectedValueOnce(
    new ApiError({ source: 'HTTP', httpStatus: 403, message: '拒绝访问' }),
  );
  await click(button('刷新'));
  expect(container.textContent).not.toContain('筛选事件');
  expect(container.textContent).toContain('告警规则');
  await click(button('重试'));
  expect(container.textContent).toContain('筛选事件');
});

it('告警规则通过独立弹框表单提交，保留版本、百分比和接收人', async () => {
  api.incidents.mockResolvedValue({ records: [], total: 0 });
  api.rules.mockResolvedValue([
    {
      id: '1',
      version: 4,
      name: '内存高水位',
      scopeType: 'HOST',
      severity: 'WARNING',
      valueKind: 'RATIO',
      enabled: true,
      threshold: 0.93,
      recoveryThreshold: 0.76,
      displayUnit: '%',
      minValue: 0,
      maxValue: 1,
      durationSeconds: 30,
      repeatIntervalSeconds: 600,
      emailEnabled: true,
      recipientUsers: [{ id: '21' }],
    },
  ]);
  api.saveRule.mockResolvedValue(undefined);
  await mount(MonitorAlertPage);
  await click(container.querySelector<HTMLInputElement>('tbody input[type="checkbox"]')!);
  await click(button('配置规则'));
  await click(document.querySelector<HTMLButtonElement>('[role="dialog"] button[type="submit"]')!);
  await tick();
  expect(api.saveRule).toHaveBeenCalledOnce();
  expect(api.saveRule.mock.calls[0]![0]).toMatchObject({
    id: '1',
    version: 4,
    threshold: 0.93,
    recoveryThreshold: 0.76,
    recipientUserIds: ['21'],
  });
  expect(api.incidents).toHaveBeenCalledTimes(2);
});
