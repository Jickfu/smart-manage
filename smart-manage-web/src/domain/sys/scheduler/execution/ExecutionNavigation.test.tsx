// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { OperationType } from '@/domain/common/page/types';
import { registerPageRegistrationModules } from '@/domain/common/registry/componentRegistry';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { menuQueryKeys } from '@/domain/sys/base/menu/queryKeys';
import { useWorkbenchStore } from '@/stores/workbench';
import JobListPage from '../job/JobListPage';
import { jobAccess } from '../job/permissions';
import ExecutionListPage from './ExecutionListPage';
import { executionAccess } from './permissions';
import { executionQueryKeys } from './queryKeys';
import registrations from './pageRegistration';

const mocks = vi.hoisted(() => ({
  jobs: vi.fn(),
  catalog: vi.fn(),
  executions: vi.fn(),
}));
vi.mock('../job/api', () => ({ jobApi: { listPage: mocks.jobs, catalog: async () => [] } }));
vi.mock('./api', () => ({ executionApi: { listPage: mocks.executions, catalog: mocks.catalog } }));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));
registerPageRegistrationModules([registrations]);

const jobId = '9000000000000000020';
const otherId = '9000000000000000021';
const catalog = [
  {
    key: 'domain:10',
    title: '系统服务',
    children: [
      {
        key: 'app:10:20',
        title: '系统管理',
        children: [
          { key: `job:${jobId}`, title: '归档（A）', children: [] },
          { key: `job:${otherId}`, title: '归档（B）', children: [] },
        ],
      },
    ],
  },
];
const menuKey = menuQueryKeys.userByApp('scheduler');
const permissionKey = ['current-user-permissions', executionAccess.prefix];
const menu = {
  level: 1,
  number: 'execution',
  targetType: 'INTERNAL_PAGE',
  component: componentKeys.schedulerExecution,
};
const props = {
  active: true,
  appNumber: 'scheduler',
  tabKey: 'list',
  componentKey: 'list',
  title: '列表',
};
let client: QueryClient;
let container: HTMLDivElement;
let root: Root;

beforeEach(() => {
  vi.clearAllMocks();
  vi.useFakeTimers();
  installJsdomBrowserStubs();
  Element.prototype.scrollIntoView = vi.fn();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  client.setQueryData(['current-user-permissions', jobAccess.prefix], [jobAccess.permissions.list]);
  client.setQueryData(permissionKey, [executionAccess.permissions.list]);
  client.setQueryData(menuKey, { routes: [menu] });
  mocks.jobs.mockImplementation(async ({ pageNum }) => ({
    records: [
      {
        id: pageNum === 1 ? jobId : otherId,
        jobName: '归档',
        number: 'ARCHIVE',
        status: 'ENABLED',
      },
    ],
    total: 21,
  }));
  mocks.catalog.mockResolvedValue(catalog);
  mocks.executions.mockResolvedValue({
    records: [{ id: '51', jobName: '归档', status: 'SUCCESS' }],
    total: 21,
  });
});

afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  container.remove();
  useWorkbenchStore.setState(useWorkbenchStore.getInitialState(), true);
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  vi.useRealTimers();
});

async function update(action: () => void) {
  await act(async () => action());
  await act(async () => vi.advanceTimersByTimeAsync(10));
}

function render(page: React.ReactNode) {
  return update(() =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          {page}
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
}

const button = () =>
  [...container.querySelectorAll('.sm-list-toolbar button')].find(
    (item): item is HTMLButtonElement => item.textContent === '执行记录',
  );
const click = (selector: string) =>
  update(() => container.querySelector<HTMLElement>(selector)!.click());
const lastRequest = () => mocks.executions.mock.lastCall![0];

it('仅有列表权限时编码不可点击，普通账号即使允许 Cron 预览也只能查看任务', async () => {
  const openBill = vi.spyOn(useWorkbenchStore.getState(), 'openBillTab').mockReturnValue('opened');
  const link = (text: string) =>
    Array.from(container.querySelectorAll<HTMLButtonElement>('tbody button')).find(
      (button) => button.textContent === text,
    );
  await render(<JobListPage {...props} />);
  expect(container.textContent).toContain('ARCHIVE');
  expect(link('ARCHIVE')).toBeUndefined();
  await update(() => {
    const { list, detail, save } = jobAccess.permissions;
    client.setQueryData(['current-user-permissions', jobAccess.prefix], [list, detail, save]);
  });
  expect(container.textContent).not.toContain('立即执行');
  expect(container.textContent).not.toContain('新增');
  await update(() => link('ARCHIVE')!.click());
  expect(openBill).toHaveBeenCalledWith(
    'scheduler',
    componentKeys.schedulerJobEdit,
    jobId,
    OperationType.VIEW,
  );
  await render(<ExecutionListPage {...props} />);
  expect(container.textContent).toContain('51');
  expect(link('51')).toBeUndefined();
});

it(
  '仅有正确的授权菜单与执行列表权限时显示入口，跨页只允许选一个任务，重复打开复用单例并重新定位',
  { timeout: 15000 },
  async () => {
    useWorkbenchStore.getState().initWorkspace('scheduler', {
      id: '32',
      number: 'scheduler',
      name: '任务调度',
      domainNumber: 'sys',
      icon: 'app',
      iconColor: '',
      seq: 1,
      description: '',
    });
    client.setQueryData(menuKey, { routes: [] });
    await render(<JobListPage {...props} />);
    expect(button()).toBeUndefined();
    await update(() => {
      client.setQueryData(menuKey, { routes: [{ ...menu, component: 'other' }] });
    });
    expect(button()).toBeUndefined();
    await update(() => {
      client.setQueryData(permissionKey, []);
      client.setQueryData(menuKey, { routes: [menu] });
    });
    expect(button()).toBeUndefined();
    await update(() => {
      client.setQueryData(permissionKey, [executionAccess.permissions.list]);
    });
    expect(button()!.disabled).toBe(true);
    await click('tbody tr[data-row-key]');
    await click('.ant-pagination-item-2 [role="button"]');
    expect(container.querySelector('tbody tr[data-row-key]')?.getAttribute('data-row-key')).toBe(
      otherId,
    );
    expect(button()!.disabled).toBe(false);
    await click('tbody tr[data-row-key]');
    expect(button()!.disabled).toBe(true);
    await click('tbody tr[data-row-key]');
    await update(() => button()!.click());
    const tabs = () =>
      useWorkbenchStore
        .getState()
        .workspaces.scheduler!.contentTabs.filter(
          (tab) => tab.componentKey === componentKeys.schedulerExecution,
        );
    const first = tabs()[0]!.context!;
    expect(first.jobId).toBe(jobId);
    await update(() => button()!.click());
    expect(tabs()).toHaveLength(1);
    expect(tabs()[0]!.context?.revision).not.toBe(first.revision);
  },
);

it(
  '任务跳转首个请求即精确过滤，手动切换和清空时间不被普通激活覆盖，显式重开才重置',
  { timeout: 15000 },
  async () => {
    const context = { jobId, revision: 'first' };
    await render(<ExecutionListPage {...props} context={context} />);
    expect(mocks.executions.mock.calls[0]![0]).toMatchObject({ jobId, pageNum: 1 });
    expect(container.querySelector('.ant-tree-node-selected')?.textContent).toBe('归档（A）');
    const initialFilters = lastRequest().filters;
    expect(JSON.parse(initialFilters)[0].field).toBe('startTime');
    await click('.sm-list-filter-summary-tag .ant-tag-close-icon');
    await click('[title="归档（B）"]');
    expect(lastRequest()).toMatchObject({ jobId: otherId, filters: undefined });
    expect(lastRequest()).not.toHaveProperty('appId');
    expect(lastRequest()).not.toHaveProperty('domainId');
    const search = () => container.querySelector<HTMLInputElement>('.sm-list-filter-search input')!;
    await update(() => {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
        search(),
        '归档',
      );
      search().dispatchEvent(new Event('input', { bubbles: true }));
    });
    await update(() => {
      search().dispatchEvent(
        new KeyboardEvent('keydown', { bubbles: true, key: 'Enter', code: 'Enter' }),
      );
    });
    await click('.ant-pagination-item-2 [role="button"]');
    expect(lastRequest()).toMatchObject({ jobId: otherId, pageNum: 2 });
    await render(<ExecutionListPage {...props} context={context} active={false} />);
    await render(<ExecutionListPage {...props} context={context} />);
    expect(lastRequest()).toMatchObject({
      jobId: otherId,
      pageNum: 2,
      filters: undefined,
      keyword: '归档',
    });
    await render(<ExecutionListPage {...props} context={{ jobId, revision: 'second' }} />);
    expect(lastRequest()).toMatchObject({
      jobId,
      pageNum: 1,
      filters: initialFilters,
      keyword: undefined,
    });
    expect(search().value).toBe('');
    await update(() => {
      client.setQueryData(executionQueryKeys.catalog(), []);
    });
    expect(container.querySelector('.ant-tree-node-selected')?.textContent).toContain(jobId);
    await click('[title="全部执行记录"]');
    expect(lastRequest()).not.toHaveProperty('jobId');
    expect(container.textContent).not.toContain('不在当前目录');
  },
);

it(
  '普通目录刷新保留手动展开的其他应用，选中任务改属时才展开新路径',
  { timeout: 15000 },
  async () => {
    const domain = catalog[0]!;
    const app = domain.children[0]!;
    const job = app.children[0]!;
    const otherJob = app.children[1]!;
    const otherApp = { key: 'app:10:21', title: '运维中心', children: [otherJob] };
    const currentApp = { ...app, children: [job] };
    mocks.catalog.mockResolvedValueOnce([{ ...domain, children: [currentApp, otherApp] }]);
    await render(<ExecutionListPage {...props} context={{ jobId, revision: 'first' }} />);
    await click('[title="系统管理"]');
    expect(lastRequest().appId).toBe('20');
    expect(lastRequest()).not.toHaveProperty('jobId');
    expect(container.querySelector('[title="归档（A）"]')).not.toBeNull();
    await click('[title="运维中心"]');
    await click('[title="归档（A）"]');
    expect(container.querySelector('[title="归档（B）"]')).not.toBeNull();
    await update(() => {
      client.setQueryData(executionQueryKeys.catalog(), [
        { ...domain, children: [currentApp, { ...otherApp, title: '运维中心改名' }] },
      ]);
    });
    expect(container.querySelector('[title="运维中心改名"]')).not.toBeNull();
    expect(container.querySelector('[title="归档（B）"]')).not.toBeNull();
    await update(() => {
      client.setQueryData(executionQueryKeys.catalog(), [
        { ...domain, children: [otherApp, { ...currentApp, key: 'app:10:22', title: '任务调度' }] },
      ]);
    });
    expect(container.querySelector('.ant-tree-node-selected')?.textContent).toBe('归档（A）');
    expect(lastRequest().jobId).toBe(jobId);
  },
);
