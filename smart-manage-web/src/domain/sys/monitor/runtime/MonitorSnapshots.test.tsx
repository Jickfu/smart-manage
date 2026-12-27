// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import { createQueryFeedbackRuntime } from '@/api/queryErrorFeedback';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import MonitorAlertPage from '../alert/MonitorAlertPage';
import SlowSqlMonitorPage from '../slowSql/SlowSqlMonitorPage';
import ThreadDiagnosticPage from '../thread/ThreadDiagnosticPage';
import RuntimeMonitorPage from './RuntimeMonitorPage';
import { runtimeMonitorQueryKeys } from './queryKeys';

const api = vi.hoisted(() => ({
  rules: vi.fn(),
  incidents: vi.fn(),
  saveRule: vi.fn(),
  instances: vi.fn(),
  clear: vi.fn(),
  updateThreshold: vi.fn(),
  fromError: vi.fn(),
  success: vi.fn(),
  warning: vi.fn(),
  confirm: vi.fn(),
  topology: vi.fn(),
  history: vi.fn(),
  hostSnapshot: vi.fn(),
  instanceSnapshot: vi.fn(),
  list: vi.fn(),
  hot: vi.fn(),
  deadlocks: vi.fn(),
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
  useOperationFeedback: () => ({
    success: api.success,
    warning: api.warning,
    fromError: api.fromError,
  }),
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
    { instanceId: 'node-1', startupId: 'process-1', hostId: 'host', current: true, online: true },
    { instanceId: 'node-2', startupId: 'process-2', hostId: 'host', current: false, online: true },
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
async function mount(
  Page: typeof SlowSqlMonitorPage,
  active = true,
  context?: Record<string, string>,
) {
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
            context={context}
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
async function enterValue(selector: string, value: string) {
  const input = container.querySelector<HTMLInputElement>(selector)!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, value);
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
  await tick();
}

async function changeCurrentNode(online = true) {
  api.instances.mockResolvedValue([
    { instanceId: 'node-1', startupId: 'process-1', hostId: 'host', current: false, online },
    { instanceId: 'node-2', startupId: 'process-2', hostId: 'host', current: true, online: true },
  ]);
  await tick(10000);
  await tick();
}

async function selectNode(instanceId: string) {
  const input = container.querySelector<HTMLInputElement>('input[aria-label="在线实例"]')!;
  expect(input.closest('[hidden],[inert]')).toBeNull();
  await act(async () => {
    input.dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
    input.click();
  });
  const option = [...document.querySelectorAll<HTMLElement>('.ant-select-item-option')].find(
    (element) => element.textContent === instanceId,
  );
  await click(option!);
  await tick();
}

it.each([
  { label: '慢 SQL', Page: SlowSqlMonitorPage, request: api.snapshot, mountedHidden: false },
  { label: '线程诊断', Page: ThreadDiagnosticPage, request: api.list, mountedHidden: true },
])(
  '$label 首次定位等待当前目录，加载失败后可重试，不查询旧缓存节点',
  async ({ Page, request, mountedHidden }) => {
    const runtime = createQueryFeedbackRuntime();
    client = runtime.queryClient;
    client.setDefaultOptions({ queries: { ...client.getDefaultOptions().queries, retry: false } });
    const show = vi.fn();
    runtime.connect({ show, close: vi.fn() });
    // 其他页签可能在本页挂载之前，也可能在本页尚未激活时写入共享目录。
    if (mountedHidden) await mount(Page, false);
    client.setQueryData(runtimeMonitorQueryKeys.instances(), [
      { instanceId: 'node-1', startupId: 'process-1', online: true, current: true },
    ]);
    await tick();
    api.instances
      .mockRejectedValueOnce(new ApiError({ source: 'NETWORK', message: '目录不可达' }))
      .mockResolvedValue([
        { instanceId: 'node-2', startupId: 'process-2', online: true, current: true },
      ]);
    request.mockResolvedValue({
      instanceId: 'node-2',
      records: [],
      threads: [],
      thresholdMs: 1000,
    });
    await mount(Page);
    expect(request).not.toHaveBeenCalled();
    expect(show).not.toHaveBeenCalled();
    await click(button('重试'));
    await tick();
    expect(request).toHaveBeenCalledExactlyOnceWith('node-2', 'process-2');
  },
);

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
  expect(api.clear).toHaveBeenCalledWith('node-1', 'process-1');
  expect(api.success).toHaveBeenCalledWith('SQL 统计已清空');
  expect(container.textContent).toContain('实例 node-1 的 Druid');
  await click(button('清空统计'));
  const pendingConfirmation = api.confirm.mock.calls[1]![0];
  await changeCurrentNode(false);
  // 旧确认在节点重新上线后仍然无效。
  await changeCurrentNode(true);
  await act(async () => {
    await pendingConfirmation.onConfirm();
  });
  expect(api.warning).toHaveBeenCalledOnce();
  expect(api.clear).toHaveBeenCalledOnce();
  expect(button('清空统计').disabled).toBe(true);
  expect(button('立即刷新').disabled).toBe(true);
  expect(container.textContent).not.toContain('实例 node-1 的 Druid');
  expect(api.snapshot).not.toHaveBeenCalledWith('node-2', 'process-2');
});

const restartedDirectory = [
  { instanceId: 'node-1', online: true, current: true, startupId: 'restarted' },
];
const startupConflict = new ApiError({
  source: 'API',
  apiCode: 100409,
  message: '数据已被其他请求修改：目标实例已重启，请刷新后重试',
});

it.each([
  { label: '慢 SQL', Page: SlowSqlMonitorPage, refresh: '立即刷新', request: api.snapshot },
  { label: '线程诊断', Page: ThreadDiagnosticPage, refresh: '刷新列表', request: api.list },
])(
  '$label 手动刷新遇到进程冲突时立即更新目录，不重试旧启动标识',
  async ({ Page, refresh, request }) => {
    const runtime = createQueryFeedbackRuntime();
    client = runtime.queryClient;
    const show = vi.fn();
    runtime.connect({ show, close: vi.fn() });
    const snapshot = { instanceId: 'node-1', records: [], threads: [], thresholdMs: 800 };
    request
      .mockResolvedValueOnce(snapshot)
      .mockRejectedValueOnce(startupConflict)
      .mockResolvedValue({ ...snapshot, thresholdMs: 3000 });
    await mount(Page);
    api.instances.mockResolvedValue(restartedDirectory);
    await click(button(refresh));
    await tick(1500);
    expect(api.instances).toHaveBeenCalledTimes(2);
    expect(request.mock.calls).toEqual([
      ['node-1', 'process-1'],
      ['node-1', 'process-1'],
      ['node-1', 'restarted'],
    ]);
    expect(show).not.toHaveBeenCalled();
  },
);

it('采集遇到进程冲突且目录仍旧时撤下旧线程，重试只刷新目录和列表', async () => {
  const result = (name: string) => ({
    instanceId: 'node-1',
    threads: [{ id: 1, name, state: 'RUNNABLE', stackTrace: [] }],
  });
  api.list.mockResolvedValueOnce(result('旧线程')).mockResolvedValue(result('新线程'));
  api.hot.mockRejectedValue(startupConflict);
  await mount(ThreadDiagnosticPage);
  await click(button('采集热点'));
  await tick();
  expect(container.textContent).not.toContain('旧线程');
  expect(api.fromError).toHaveBeenCalledWith(startupConflict);
  await selectNode('node-2');
  expect(api.list).toHaveBeenLastCalledWith('node-2', 'process-2');
  await selectNode('node-1');
  expect(api.list).toHaveBeenCalledTimes(2);
  expect(button('采集热点').disabled).toBe(true);
  api.instances.mockResolvedValue(restartedDirectory);
  await click(button('重试'));
  await tick();
  expect(api.hot).toHaveBeenCalledOnce();
  expect(api.list).toHaveBeenLastCalledWith('node-1', 'restarted');
  expect(container.textContent).toContain('新线程');
});

it('线程页迟到的进程冲突作废同一进程的慢 SQL 确认，重开页签也不能复用旧统计', async () => {
  const Tabs: typeof SlowSqlMonitorPage = (props) => (
    <>
      <ThreadDiagnosticPage {...props} active={!props.active} />
      {props.active && <SlowSqlMonitorPage {...props} />}
    </>
  );
  let rejectList!: (error: ApiError) => void;
  api.list.mockReturnValue(
    new Promise((_resolve, reject) => {
      rejectList = reject;
    }),
  );
  api.snapshot.mockResolvedValue({ instanceId: 'node-1', records: [], thresholdMs: 800 });
  api.clear.mockImplementation(api.snapshot);
  await mount(Tabs, false);
  await mount(Tabs);
  await click(button('清空统计'));
  const confirmation = api.confirm.mock.calls[0]![0];
  await act(async () => rejectList(startupConflict));
  // 冲突已经返回，页面还未收到缓存变更通知时也不能提交旧确认。
  await act(async () => confirmation.onConfirm());
  expect(api.clear).not.toHaveBeenCalled();
  await tick();
  expect(container.textContent).not.toContain('当前阈值 800 ms');

  await mount(SlowSqlMonitorPage);
  expect(api.snapshot).toHaveBeenCalledOnce();
  expect(button('清空统计').disabled).toBe(true);
  expect(container.textContent).not.toContain('当前阈值 800 ms');
  api.instances.mockResolvedValue(restartedDirectory);
  await click(button('重试'));
  await tick();
  expect(api.snapshot).toHaveBeenLastCalledWith('node-1', 'restarted');
  expect(button('清空统计').disabled).toBe(false);
});

it('短暂离线后重选同一进程，线程采集结束前不能重复采集或刷新', async () => {
  const result = { instanceId: 'node-1', threads: [] };
  api.list.mockResolvedValue(result);
  let finish!: (value: typeof result) => void;
  api.hot.mockReturnValue(
    new Promise((resolve) => {
      finish = resolve;
    }),
  );
  await mount(ThreadDiagnosticPage);
  await click(button('采集热点'));
  await changeCurrentNode(false);
  await changeCurrentNode(true);
  await selectNode('node-1');
  expect(api.list).toHaveBeenCalledOnce();
  expect(button('采集热点').disabled).toBe(true);
  expect(button('刷新列表').disabled).toBe(true);
  await act(async () => finish(result));
  await tick();
  expect(button('采集热点').disabled).toBe(false);
  expect(api.list).toHaveBeenCalledTimes(2);
});

it('慢 SQL 短暂离线后重选同一进程，在途命令继续阻止阈值调整和清空', async () => {
  const initial = { instanceId: 'node-1', thresholdMs: 800, records: [] };
  api.snapshot.mockResolvedValue(initial);
  let finish!: (result: typeof initial) => void;
  api.updateThreshold
    .mockReturnValueOnce(
      new Promise((resolve) => {
        finish = resolve;
      }),
    )
    .mockResolvedValue({ ...initial, thresholdMs: 2700 });
  await mount(SlowSqlMonitorPage);
  await enterValue('#slow-sql-threshold', '1500');
  await click(button('应用阈值'));
  await changeCurrentNode(false);
  await changeCurrentNode(true);
  await selectNode('node-1');
  expect(container.querySelector<HTMLInputElement>('#slow-sql-threshold')?.disabled).toBe(true);
  expect(button('清空统计').disabled).toBe(true);
  await act(async () => finish({ ...initial, thresholdMs: 1500 }));
  await tick();
  expect(button('清空统计').disabled).toBe(false);
  await enterValue('#slow-sql-threshold', '2700');
  await click(button('应用阈值'));
  expect(container.textContent).toContain('当前阈值 2700 ms');
});

it('同名实例重启时作废原清空确认、阈值草稿和旧统计', async () => {
  const stat = { instanceId: 'node-1', records: [] };
  api.snapshot
    .mockResolvedValueOnce({ ...stat, thresholdMs: 800 })
    .mockResolvedValue({ ...stat, thresholdMs: 3000 });
  await mount(SlowSqlMonitorPage);
  await enterValue('#slow-sql-threshold', '2000');
  await click(button('清空统计'));
  api.instances.mockResolvedValue(restartedDirectory);
  await tick(10000);
  await tick();
  await act(async () => api.confirm.mock.calls[0]![0].onConfirm());
  expect(api.clear).not.toHaveBeenCalled();
  expect(api.warning).toHaveBeenCalledOnce();
  expect(api.snapshot).toHaveBeenLastCalledWith('node-1', 'restarted');
  expect(container.textContent).toContain('当前阈值 3000 ms');
  expect(container.querySelector<HTMLInputElement>('#slow-sql-threshold')?.value).toBe('3000');
  expect(button('应用阈值').disabled).toBe(true);
});

it.each(['重启', '失败', '取消'])(
  '清空确认等待目录轮询，遇到%s时不能使用原缓存',
  async (outcome) => {
    api.snapshot.mockResolvedValue({ instanceId: 'node-1', records: [], thresholdMs: 1000 });
    await mount(SlowSqlMonitorPage);
    await click(button('清空统计'));
    let finish!: () => void;
    api.instances.mockReturnValue(
      new Promise((resolve, reject) => {
        finish = () =>
          outcome === '失败' ? reject(new Error('目录不可达')) : resolve(restartedDirectory);
      }),
    );
    await tick(10000);
    await act(async () => {
      const confirmation = api.confirm.mock.calls[0]![0].onConfirm();
      if (outcome === '取消')
        await client.cancelQueries({ queryKey: runtimeMonitorQueryKeys.instances() });
      finish();
      await confirmation;
    });
    expect(api.instances).toHaveBeenCalledTimes(2);
    expect(api.clear).not.toHaveBeenCalled();
    expect(api.warning).toHaveBeenCalledOnce();
  },
);

it('应用慢 SQL 阈值时切回页签，迟到的旧读取不能覆盖命令结果', async () => {
  const previous = { instanceId: 'node-1', thresholdMs: 800, records: [] };
  let finishRead!: (value: typeof previous) => void;
  let finishCommand!: (value: typeof previous) => void;
  api.snapshot.mockResolvedValueOnce(previous).mockReturnValue(
    new Promise((resolve) => {
      finishRead = resolve;
    }),
  );
  api.updateThreshold.mockReturnValue(
    new Promise((resolve) => {
      finishCommand = resolve;
    }),
  );
  await mount(SlowSqlMonitorPage);
  await enterValue('#slow-sql-threshold', '2000');
  await click(button('应用阈值'));
  expect(api.updateThreshold).toHaveBeenCalledWith('node-1', 2000, 'process-1');
  await mount(SlowSqlMonitorPage, false);
  await mount(SlowSqlMonitorPage);
  expect(api.snapshot).toHaveBeenCalledTimes(2);
  await act(async () => finishCommand({ ...previous, thresholdMs: 2000 }));
  await tick();
  expect(container.textContent).toContain('当前阈值 2000 ms');
  await act(async () => finishRead(previous));
  await tick();
  expect(container.textContent).toContain('当前阈值 2000 ms');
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

it('重新选择已结束的线程时撤下缓存的实时调用栈并禁用复制', async () => {
  const threads = [1, 2].map((id) => ({
    id,
    name: '线程' + id,
    state: 'RUNNABLE',
    stackTrace: ['调用栈' + id],
  }));
  api.list.mockResolvedValue({ instanceId: 'node-1', threads });
  api.detail
    .mockResolvedValueOnce({ instanceId: 'node-1', threads: [threads[0]] })
    .mockResolvedValueOnce({ instanceId: 'node-1', threads: [threads[1]] })
    .mockRejectedValueOnce(new ApiError({ source: 'API', apiCode: 100404, message: '线程已结束' }));
  await mount(ThreadDiagnosticPage);
  const selectThread = (id: number) =>
    click(container.querySelector<HTMLElement>(`tr[data-row-key="${id}"]`)!);
  await selectThread(1);
  expect(container.textContent).toContain('调用栈1');
  await selectThread(2);
  expect(container.textContent).toContain('调用栈2');
  await selectThread(1);
  expect(container.textContent).not.toContain('调用栈1');
  expect(button('复制').disabled).toBe(true);
});

it('同名实例重启后线程列表重读，同号线程不沿用旧选择和调用栈', async () => {
  const result = (name: string) => ({
    instanceId: 'node-1',
    threads: [{ id: 1, name, state: 'RUNNABLE', stackTrace: [name + '调用栈'] }],
  });
  api.list.mockResolvedValueOnce(result('旧线程')).mockResolvedValue(result('新线程'));
  api.detail.mockResolvedValueOnce(result('旧线程')).mockResolvedValue(result('新线程'));
  await mount(ThreadDiagnosticPage);
  await click(container.querySelector<HTMLElement>('tr[data-row-key]')!);
  expect(container.textContent).toContain('旧线程调用栈');
  api.instances.mockResolvedValue(restartedDirectory);
  await tick(10000);
  await tick();
  expect(api.list).toHaveBeenLastCalledWith('node-1', 'restarted');
  expect(api.detail).toHaveBeenCalledOnce();
  expect(container.textContent).toContain('新线程');
  expect(container.textContent).not.toContain('旧线程');
  expect(button('复制').disabled).toBe(true);
  await click(container.querySelector<HTMLElement>('tr[data-row-key]')!);
  expect(api.detail).toHaveBeenLastCalledWith('node-1', 1, 'restarted');
  expect(container.textContent).toContain('新线程调用栈');
});

it.each([
  { label: '慢 SQL', Page: SlowSqlMonitorPage, request: api.snapshot },
  { label: '线程诊断', Page: ThreadDiagnosticPage, request: api.list },
])('$label 精确定位同一进程，重复进入拒绝旧进程且不自动执行命令', async ({ Page, request }) => {
  request.mockResolvedValue({ instanceId: 'node-2', records: [], threads: [], thresholdMs: 500 });
  await mount(Page, true, { instanceId: 'node-2', startupId: 'process-2', revision: '1' });
  expect(request).toHaveBeenCalledExactlyOnceWith('node-2', 'process-2');
  await mount(Page, true, { instanceId: 'node-2', startupId: 'gone', revision: '2' });
  expect(request).toHaveBeenCalledOnce();
  expect(container.textContent).toContain('未选中在线实例');
  await mount(Page, true, { instanceId: 'node-1', startupId: 'process-1', revision: '3' });
  expect(request).toHaveBeenLastCalledWith('node-1', 'process-1');
  for (const command of [api.hot, api.deadlocks, api.clear, api.updateThreshold]) {
    expect(command).not.toHaveBeenCalled();
  }
});

it('主机定位优先同主机在线实例，找不到目标时不切换到其他主机', async () => {
  api.topology.mockResolvedValue([]);
  api.history.mockResolvedValue([]);
  api.hostSnapshot.mockResolvedValue({ status: 'UNAVAILABLE' });
  api.instanceSnapshot.mockResolvedValue({ status: 'UNAVAILABLE' });
  api.instances.mockResolvedValue([
    { instanceId: 'current', hostId: 'other', lifecycle: 'ACTIVE', online: true, current: true },
    { instanceId: 'offline', hostId: 'host', lifecycle: 'ACTIVE', online: false },
    {
      instanceId: 'online',
      hostId: 'host',
      lifecycle: 'ACTIVE',
      online: true,
      startupId: 'target',
    },
  ]);
  await mount(RuntimeMonitorPage, true, { hostId: 'host', revision: '1' });
  expect(api.instanceSnapshot).toHaveBeenCalledExactlyOnceWith('online', 'target');
  expect(api.hostSnapshot).toHaveBeenCalledExactlyOnceWith('host');
  await mount(RuntimeMonitorPage, true, { hostId: 'absent', revision: '2' });
  expect(api.hostSnapshot).toHaveBeenCalledOnce();
  expect(api.instanceSnapshot).toHaveBeenCalledOnce();
});

it('筛选不掩盖死锁总数，定位持有者时只读取同一批快照', async () => {
  const threads = [
    {
      id: 1,
      name: 'worker-1',
      state: 'BLOCKED',
      deadlocked: true,
      stackTrace: ['wait'],
      lockOwnerId: '2',
      lockOwnerName: 'worker-2',
    },
    {
      id: 2,
      name: 'worker-2',
      state: 'BLOCKED',
      deadlocked: true,
      stackTrace: ['owner'],
      lockedMonitors: ['monitor-link'],
      lockedSynchronizers: ['sync-link'],
    },
  ];
  api.list.mockResolvedValue({ instanceId: 'node-1', threads: [] });
  api.deadlocks.mockResolvedValue({ instanceId: 'node-1', threads });
  await mount(ThreadDiagnosticPage);
  await enterValue('input[placeholder="过滤线程名称"]', 'unmatched');
  await click(button('检测死锁'));
  expect(api.deadlocks).toHaveBeenCalledExactlyOnceWith({
    instanceId: 'node-1',
    startupId: 'process-1',
    maxDepth: 128,
  });
  expect(container.textContent).toContain('发现 2 个死锁线程');
  expect(container.textContent).toContain('筛选命中 0 / 2');
  expect(button('复制').disabled).toBe(true);
  await click(button('清空筛选'));
  await enterValue('input[placeholder="过滤线程名称"]', 'worker-1');
  await click(button('定位持有线程'));
  expect(container.textContent).toContain('owner');
  expect(container.textContent).toContain('monitor-link');
  expect(container.textContent).toContain('sync-link');
  expect(api.detail).not.toHaveBeenCalled();
});

it('线程采集默认选中首个匹配项，过滤掉所选线程后隐藏堆栈并停止复制', async () => {
  const result = {
    instanceId: 'node-1',
    threads: ['worker', 'scheduler'].map((name, index) => ({
      id: index + 1,
      name,
      state: 'RUNNABLE',
      stackTrace: [name + 'Stack'],
    })),
  };
  api.list.mockResolvedValue(result);
  api.hot.mockResolvedValue({ ...result, sampleMillis: 1043 });
  await mount(ThreadDiagnosticPage);
  const selector = 'input[placeholder="过滤线程名称"]';
  await enterValue(selector, 'scheduler');
  await click(button('采集热点'));
  expect(container.textContent).toContain('实测 1043 ms');
  expect(container.textContent).toContain('schedulerStack');
  expect(container.textContent).not.toContain('workerStack');
  await enterValue(selector, 'no-match');
  expect(container.textContent).not.toContain('schedulerStack');
  expect(button('复制').disabled).toBe(true);
  await click(button('采集热点'));
  expect(button('复制').disabled).toBe(true);
  expect(api.detail).not.toHaveBeenCalled();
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
  expect(api.instanceSnapshot).not.toHaveBeenCalledWith('node-2', expect.anything());
});

it('告警事件按对象或摘要独立查询，事件被拒绝后移除旧记录，不影响规则表', async () => {
  api.rules.mockResolvedValue([]);
  api.incidents.mockResolvedValue({
    records: [{ id: '1', scopeType: 'DATABASE', scopeId: 'PostgreSQL', summary: '旧事件' }],
    total: 1,
  });
  await mount(MonitorAlertPage);
  expect(container.textContent).toContain('旧事件');
  expect(container.textContent).toContain('数据库 / PostgreSQL');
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

it.each([
  { enabled: true, recipients: [{ id: '21' }] },
  { enabled: false, recipients: [] },
])(
  '告警规则启用状态为 $enabled 时按实际投递条件校验接收人，保留版本与百分比',
  async ({ enabled, recipients }) => {
    api.incidents.mockResolvedValue({ records: [], total: 0 });
    api.rules.mockResolvedValue([
      {
        id: '1',
        version: 4,
        name: '内存高水位',
        scopeType: 'HOST',
        severity: 'WARNING',
        valueKind: 'RATIO',
        enabled,
        threshold: 0.93,
        recoveryThreshold: 0.76,
        displayUnit: '%',
        minValue: 0,
        maxValue: 1,
        durationSeconds: 30,
        repeatIntervalSeconds: 600,
        emailEnabled: true,
        recipientUsers: recipients,
      },
    ]);
    api.saveRule.mockResolvedValue(undefined);
    await mount(MonitorAlertPage);
    await click(container.querySelector<HTMLInputElement>('tbody input[type="checkbox"]')!);
    await click(button('配置规则'));
    await click(
      document.querySelector<HTMLButtonElement>('[role="dialog"] button[type="submit"]')!,
    );
    await tick();
    expect(api.saveRule).toHaveBeenCalledOnce();
    expect(api.saveRule.mock.calls[0]![0]).toMatchObject({
      id: '1',
      version: 4,
      threshold: 0.93,
      recoveryThreshold: 0.76,
      enabled,
      emailEnabled: true,
      recipientUserIds: recipients.map((item) => item.id),
    });
    expect(api.incidents).toHaveBeenCalledTimes(2);
  },
);
