// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { runtimeApi } from '../runtime/api';
import { monitorAccess } from '../runtime/monitor/permissions';
import ProcessHome from './ProcessHome';

const access = vi.hoisted(() => ({ can: vi.fn(() => true), error: null }));
vi.mock('@/domain/common/page/access/usePermissionAccess', () => ({
  usePermissionAccess: () => access,
}));
vi.mock('@/domain/common/home/QuickLaunchCard', () => ({ default: () => <div>快速发起</div> }));
vi.mock('../runtime/api', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../runtime/api')>();
  return { ...actual, runtimeApi: { instances: vi.fn(), monitor: vi.fn(), notices: vi.fn() } };
});

let host: HTMLDivElement;
let root: Root;
let client: QueryClient;
const page = (total: number) => ({ pageNum: 1, pageSize: 1, total, records: [] });
beforeEach(() => {
  installJsdomBrowserStubs();
  host = document.createElement('div');
  root = createRoot(host);
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  access.can.mockReturnValue(true);
  vi.mocked(runtimeApi.instances).mockResolvedValueOnce(page(21)).mockResolvedValue(page(2));
  vi.mocked(runtimeApi.monitor).mockResolvedValue(page(37));
  vi.mocked(runtimeApi.notices).mockResolvedValue(page(0));
});
afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  vi.resetAllMocks();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});
async function render(active = true) {
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ProcessHome active={active} />
      </QueryClientProvider>,
    ),
  );
}
it('只在激活时按管理列表状态查询总量，分区刷新不请求其他卡片', async () => {
  await render(false);
  expect(runtimeApi.instances).not.toHaveBeenCalled();
  expect(runtimeApi.monitor).not.toHaveBeenCalled();
  expect(runtimeApi.notices).not.toHaveBeenCalled();
  await render();
  await vi.waitFor(() =>
    expect([...host.querySelectorAll('strong')].map((value) => value.textContent)).toEqual([
      '21',
      '2',
      '37',
      '0',
    ]),
  );
  const forms = [
    ...vi.mocked(runtimeApi.instances).mock.calls.map(([, form]) => form),
    vi.mocked(runtimeApi.monitor).mock.calls[0]![0],
    vi.mocked(runtimeApi.notices).mock.calls[0]![0],
  ];
  expect(forms.map((form) => JSON.parse(form.filters!)[0].values[0])).toEqual([
    'RUNNING',
    'SUSPENDED',
    'TODO',
    'FAILED',
  ]);
  await act(async () =>
    host.querySelector<HTMLButtonElement>('[aria-label="刷新流程实例"]')!.click(),
  );
  expect(runtimeApi.instances).toHaveBeenCalledTimes(4);
  expect(runtimeApi.monitor).toHaveBeenCalledOnce();
  expect(runtimeApi.notices).toHaveBeenCalledOnce();
});
it('仅有任务监控权限时不查询或显示实例和投递数据', async () => {
  access.can.mockImplementation(
    (permission?: string) => permission === monitorAccess.permissions.listPage,
  );
  await render();
  await vi.waitFor(() => expect(host.textContent).toContain('37'));
  expect(host.textContent).toContain('快速发起');
  expect(host.textContent).not.toContain('消息投递失败');
  expect(host.textContent).not.toContain('流程实例');
  expect(runtimeApi.instances).not.toHaveBeenCalled();
  expect(runtimeApi.notices).not.toHaveBeenCalled();
});
