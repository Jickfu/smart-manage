// @vitest-environment jsdom
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { ApiError } from '@/api/ApiError';
import { createQueryFeedbackRuntime } from '@/api/queryErrorFeedback';
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { onlineManager, QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import SingletonListPage from './SingletonListPage';
import { singletonApi } from './api';
import { singletonQueryKeys } from './queryKeys';
import type { SingletonTask } from './types';
const mocks = vi.hoisted(() => ({
  feedback: { success: vi.fn(), warning: vi.fn(), fromError: vi.fn() },
  confirm: vi.fn(),
}));
vi.mock('./api', () => ({ singletonApi: { listPage: vi.fn(), control: vi.fn() } }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => mocks.feedback,
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => mocks.confirm,
}));
let container: HTMLDivElement;
let root: Root;
let client: QueryClient;
let task: SingletonTask;
beforeEach(() => {
  vi.clearAllMocks();
  installJsdomBrowserStubs();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity }, mutations: { retry: false } },
  });
  client.setQueryData(['current-user-permissions', 'sys:scheduler:singleton'], ['*']);
  task = {
    number: 'test:loop',
    name: '循环任务',
    appNumber: 'scheduler',
    description: '验证',
    controllable: true,
    available: true,
    requested: false,
    version: 3,
    state: 'STOPPED',
    generation: '0',
  };
  vi.mocked(singletonApi.listPage).mockImplementation(async () => ({
    total: 1,
    pageNum: 1,
    pageSize: 20,
    records: [task],
  }));
  vi.mocked(singletonApi.control).mockResolvedValue('');
  mocks.confirm.mockResolvedValue(false);
});
afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  container.remove();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});
async function mountPage(active: boolean) {
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          <SingletonListPage
            appNumber="scheduler"
            componentKey="sys/scheduler/singleton"
            tabKey="singleton"
            title="常驻任务"
            active={active}
          />
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
}
async function renderPage() {
  await mountPage(false);
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 30));
  });
  const radio = container.querySelector<HTMLInputElement>('input[type="radio"]');
  expect(radio).toBeTruthy();
  await act(async () => radio!.click());
}
function button(label: string) {
  return [...container.querySelectorAll<HTMLButtonElement>('button')].find(
    (item) => item.textContent?.replace(/\s/g, '') === label,
  )!;
}
it.each([403, 404])('列表返回 %s 后暂停轮询，手动重试成功后恢复', async (httpStatus) => {
  vi.useFakeTimers();
  try {
    const advance = async (duration: number) =>
      act(async () => {
        await vi.advanceTimersByTimeAsync(duration);
      });
    await mountPage(true);
    await advance(100);
    const list = vi.mocked(singletonApi.listPage);
    expect(list).toHaveBeenCalledOnce();
    list.mockRejectedValueOnce(new ApiError({ source: 'HTTP', httpStatus, message: '无可用数据' }));
    await advance(15000);
    expect(list).toHaveBeenCalledTimes(2);
    await act(async () => button('重试').click());
    await advance(5100);
    expect(list).toHaveBeenCalledTimes(4);
    await mountPage(false);
    await advance(10000);
    expect(list).toHaveBeenCalledTimes(4);
  } finally {
    vi.useRealTimers();
  }
});
it('首次无缓存即被拒后，网络重连和重试断网都不恢复轮询，成功后才恢复', async () => {
  vi.useFakeTimers();
  const online = onlineManager.isOnline();
  try {
    client.clear();
    client = createQueryFeedbackRuntime().queryClient;
    client.setQueryData(['current-user-permissions', 'sys:scheduler:singleton'], ['*']);
    const list = vi.mocked(singletonApi.listPage);
    list.mockRejectedValueOnce(
      new ApiError({ source: 'HTTP', httpStatus: 403, message: '无可用数据' }),
    );
    const advance = async (duration: number) =>
      act(async () => {
        await vi.advanceTimersByTimeAsync(duration);
      });
    await mountPage(true);
    await advance(100);
    await act(async () => {
      onlineManager.setOnline(false);
      onlineManager.setOnline(true);
    });
    await advance(12000);
    expect(list).toHaveBeenCalledOnce();
    list.mockRejectedValueOnce(new ApiError({ source: 'NETWORK', message: '网络不可用' }));
    await act(async () => button('重试').click());
    await advance(15000);
    expect(list).toHaveBeenCalledTimes(2);
    await act(async () => button('重试').click());
    await advance(5100);
    expect(list).toHaveBeenCalledTimes(4);
  } finally {
    onlineManager.setOnline(online);
    vi.useRealTimers();
  }
});

it('确认绑定原任务和版本，刷新不替换待确认命令；成功只报告运行期望', async () => {
  await renderPage();
  expect(button('启动').disabled).toBe(false);
  await act(async () => button('启动').click());
  expect(singletonApi.control).not.toHaveBeenCalled();
  const options = mocks.confirm.mock.calls[0]![0] as {
    description: string;
    onConfirm: () => Promise<unknown>;
  };
  expect(options.description).toContain('test:loop');
  task = { ...task, version: 4 };
  await act(async () => {
    await client.invalidateQueries({ queryKey: singletonQueryKeys.lists() });
  });
  await act(async () => {
    await options.onConfirm();
  });
  expect(singletonApi.control).toHaveBeenCalledWith({
    number: 'test:loop',
    version: 3,
    requested: true,
  });
  expect(mocks.feedback.success).toHaveBeenCalledWith('运行期望已更新，请查看实际运行状态');
});
it('按实际状态筛选会清空单选，即使原记录仍出现在结果内', async () => {
  await renderPage();
  expect(button('启动').disabled).toBe(false);
  const stateHeader = [...container.querySelectorAll('.ant-table-header th')].find(
    (header) => header.textContent === '实际状态',
  )!;
  await act(async () =>
    stateHeader.querySelector<HTMLElement>('.ant-table-filter-trigger')!.click(),
  );
  const popup = document.querySelector('.sm-list-column-filter')!;
  const stopped = [...popup.querySelectorAll('label')].find(
    (label) => label.textContent === '已停止',
  )!;
  await act(async () => stopped.querySelector<HTMLInputElement>('input')!.click());
  await act(async () =>
    [...popup.querySelectorAll('button')]
      .find((item) => item.textContent?.replace(/\s/g, '') === '确定')!
      .click(),
  );
  expect(singletonApi.listPage).toHaveBeenLastCalledWith(
    expect.objectContaining({
      filters: JSON.stringify([
        { field: 'state', type: 'enum', operator: 'IN', values: ['STOPPED'] },
      ]),
    }),
  );
  expect(button('启动').disabled).toBe(true);
});

it('停止收束和未知状态不能重新启动，未装配任务不能控制', async () => {
  task = { ...task, state: 'STOPPING', ownerInstanceId: 'node-a' };
  await renderPage();
  expect(button('启动').disabled).toBe(true);
  expect(button('停止').disabled).toBe(true);
  task = { ...task, state: 'UNKNOWN', requested: true, available: false };
  await act(async () => {
    await client.invalidateQueries({ queryKey: singletonQueryKeys.lists() });
  });
  expect(button('启动').disabled).toBe(true);
  expect(button('停止').disabled).toBe(true);
});

it('无详情权限时显示任务名称但不提供打开详情的操作', async () => {
  client.setQueryData(
    ['current-user-permissions', 'sys:scheduler:singleton'],
    ['sys:scheduler:singleton:listPage'],
  );
  await renderPage();
  expect(container.textContent).toContain('循环任务');
  expect(button('循环任务')).toBeUndefined();
});

it('明确拒绝后恢复成功也不能沿用之前选中的控制对象', async () => {
  await renderPage();
  vi.mocked(singletonApi.listPage).mockRejectedValueOnce(
    new ApiError({ source: 'HTTP', httpStatus: 403, message: '访问被拒绝' }),
  );
  await act(async () => {
    await client.invalidateQueries({ queryKey: singletonQueryKeys.lists() });
  });
  await vi.waitFor(() => expect(button('重试')).toBeDefined());
  await act(async () => button('重试').click());
  await vi.waitFor(() => expect(button('启动')?.disabled).toBe(true));
});
