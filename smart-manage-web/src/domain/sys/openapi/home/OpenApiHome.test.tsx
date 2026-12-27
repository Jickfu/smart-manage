// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import { OperationType } from '@/domain/common/page/types';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { useWorkbenchStore } from '@/stores/workbench';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { openApiQueryKeys } from '../queryKeys';
import { openApiHomeApi, type InvocationOverview } from './api';
import OpenApiHome from './OpenApiHome';

vi.mock('@/domain/common/home/QuickLaunchCard', () => ({ default: () => null }));
vi.mock('./api', () => ({
  openApiHomeApi: { applications: vi.fn(), catalog: vi.fn(), invocations: vi.fn() },
}));

const permissions = ['current-user-permissions', 'sys:openapi'];
const failure = {
  id: '9000000000000000012',
  requestTime: '2026-12-28 01:12:30',
  resultType: 'ACCESS_DENIED',
};
const overview: InvocationOverview = {
  todayTotal: '8',
  todaySuccess: '7',
  hours: [{ startTime: '2026-12-27 23:40:01', total: '1002', failed: 2 }],
  operations: [{ key: 'sys.basicData.items.queryByCategory', total: 15 }],
  applications: [{ key: 'app-123', total: '12' }],
  failures: [failure],
};

let client: QueryClient;
let container: HTMLDivElement;
let root: Root;
beforeEach(() => {
  vi.useFakeTimers();
  installJsdomBrowserStubs();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  vi.mocked(openApiHomeApi.applications).mockResolvedValue({ enabled: 35 });
  vi.mocked(openApiHomeApi.catalog).mockResolvedValue({ published: '17' });
  vi.mocked(openApiHomeApi.invocations).mockResolvedValue(overview);
});

afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  container.remove();
  vi.clearAllMocks();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  vi.useRealTimers();
});

async function render(access: string[], active = true) {
  await act(async () => {
    client.setQueryData(permissions, access);
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          <OpenApiHome active={active} />
        </ConfigProvider>
      </QueryClientProvider>,
    );
  });
  await act(async () => vi.advanceTimersByTimeAsync(40));
}

const values = () =>
  Array.from(
    container.querySelectorAll('.sm-app-home-metric-value, [aria-label="今日成功率"]'),
    (node) => node.textContent,
  );
async function click(label: string) {
  const target = Array.from(container.querySelectorAll('button,label')).find(
    (node) => node.textContent?.replaceAll(' ', '') === label.replaceAll(' ', ''),
  );
  expect(target).toBeDefined();
  await act(async () => (target as HTMLElement).click());
  await act(async () => vi.advanceTimersByTimeAsync(40));
}

it('按各自列表权限请求，撤销权限立即移除旧指标、失败记录与排行，后台不轮询', async () => {
  await render(['*'], false);
  for (const query of Object.values(openApiHomeApi)) expect(query).not.toHaveBeenCalled();
  await render(['sys:openapi:catalog:listPage']);
  expect(values()).toEqual(['17']);
  expect(openApiHomeApi.applications).not.toHaveBeenCalled();
  expect(openApiHomeApi.invocations).not.toHaveBeenCalled();
  expect(container.querySelector('.sm-home-card-span-4')).toBeTruthy();
  await render(['sys:openapi:invocation:listPage']);
  expect(values()).toEqual(['8', '87.5%']);
  expect(container.textContent).toContain(failure.requestTime);
  await render(['sys:openapi:application:listPage']);
  expect(values()).toEqual(['35']);
  expect(container.textContent).not.toContain(failure.requestTime);
  expect(container.textContent).not.toContain(overview.operations[0]!.key);
  await render([]);
  expect(container.querySelector('.sm-home-card-grid')).toBeNull();
  await act(async () => vi.advanceTimersByTimeAsync(60_000));
  expect(openApiHomeApi.invocations).toHaveBeenCalledTimes(1);
});

it('提供滚动小时原值、两类调用排行和精确失败详情', async () => {
  const open = vi.spyOn(useWorkbenchStore.getState(), 'openBillTab').mockReturnValue('opened');
  await render(['*']);
  expect(values()).toEqual(['35', '17', '8', '87.5%']);
  expect(container.textContent).toContain(overview.operations[0]!.key);
  expect(container.textContent).toContain('访问拒绝');
  await click('第三方应用');
  expect(container.textContent).toContain('app-123');
  await click('数据表');
  expect(container.textContent).toContain('2026-12-27 23:40:01');
  expect(container.textContent).toContain('1,002');
  await click(failure.requestTime);
  expect(open).toHaveBeenCalledWith(
    'openapi',
    componentKeys.openApiInvocationDetail,
    failure.id,
    OperationType.VIEW,
    { requestTime: failure.requestTime },
  );
});

it('图标刷新限定已授权的接入统计，后台刷新失败保留调用趋势并提示上次更新时间', async () => {
  await render(['sys:openapi:catalog:listPage', 'sys:openapi:invocation:listPage']);
  const refresh = container.querySelector<HTMLButtonElement>('button[aria-label="刷新接入概况"]')!;
  expect(refresh.textContent).toBe('');
  await act(async () => refresh.click());
  expect(openApiHomeApi.applications).not.toHaveBeenCalled();
  expect(openApiHomeApi.catalog).toHaveBeenCalledTimes(2);
  expect(openApiHomeApi.invocations).toHaveBeenCalledOnce();

  vi.mocked(openApiHomeApi.invocations).mockRejectedValueOnce(new Error('网络中断'));
  await act(async () => vi.advanceTimersByTimeAsync(60_100));
  expect(container.textContent).toContain('调用统计刷新失败，当前显示');
  expect(container.textContent).toContain(failure.requestTime);
  expect(values()).toEqual(['17', '8', '87.5%']);
});

it('已缓存的调用统计遭拒后不可见且停止轮询，重试成功时区分零调用与零成功率', async () => {
  await render(['*']);
  vi.mocked(openApiHomeApi.invocations).mockRejectedValueOnce(
    new ApiError({ source: 'API', apiCode: 100403, message: '无权访问调用统计' }),
  );
  await act(async () => client.invalidateQueries({ queryKey: openApiQueryKeys.homeInvocations() }));
  await act(async () => vi.advanceTimersByTimeAsync(60_100));
  expect(values()).toEqual(['35', '17']);
  expect(container.textContent).not.toContain(failure.requestTime);
  expect(openApiHomeApi.invocations).toHaveBeenCalledTimes(2);
  vi.mocked(openApiHomeApi.invocations).mockResolvedValueOnce({
    ...overview,
    todayTotal: '0',
    todaySuccess: 0,
    failures: [],
    applications: [],
    operations: [],
  });
  await click('重试');
  expect(values()).toEqual(['35', '17', '0', '—']);
  expect(container.textContent).toContain('近 24 小时无失败调用');
});
