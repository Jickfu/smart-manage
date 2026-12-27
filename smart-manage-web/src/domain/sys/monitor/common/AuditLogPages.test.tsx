// @vitest-environment jsdom
import { act, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { useWorkbenchStore } from '@/stores/workbench';
import { registerPageRegistrationModules } from '@/domain/common/registry/componentRegistry';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { menuQueryKeys } from '../../base/menu/queryKeys';
import LoginLogPage from '../loginLog/LoginLogPage';
import LoginLogDetailPage from '../loginLog/LoginLogDetailPage';
import loginRegistrations from '../loginLog/pageRegistration';
import { loginLogAccess } from '../loginLog/permissions';
import OperateLogPage from '../operateLog/OperateLogPage';
import operateRegistrations from '../operateLog/pageRegistration';
import { operateLogAccess } from '../operateLog/permissions';

const api = vi.hoisted(() => ({ listPage: vi.fn(), detail: vi.fn() }));
vi.mock('../loginLog/api', () => ({ loginLogApi: api }));
vi.mock('../operateLog/api', () => ({ operateLogApi: api }));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));
registerPageRegistrationModules([loginRegistrations, operateRegistrations]);

const props = {
  appNumber: 'monitor',
  componentKey: 'test',
  tabKey: 'test',
  title: '日志',
  active: true,
};
const record = {
  id: '123456789012345678',
  eventType: 'LOGIN_SUCCESS',
  success: true,
  createTime: '2025-03-07 12:36:00',
  traceId: 'full-trace-id-that-should-never-be-shortened-in-queries',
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
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  api.listPage.mockResolvedValue({ records: [record], pageNum: 1, pageSize: 20, total: 1 });
  api.detail.mockResolvedValue(record);
});
afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  container.remove();
  useWorkbenchStore.setState(useWorkbenchStore.getInitialState(), true);
  vi.restoreAllMocks();
  vi.resetAllMocks();
  vi.unstubAllGlobals();
  vi.useRealTimers();
});
async function update(action: () => void) {
  await act(async () => action());
  await act(async () => vi.advanceTimersByTimeAsync(40));
}
async function render(page: ReactNode) {
  await update(() =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          {page}
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
}
function button(label: string) {
  return [...container.querySelectorAll('button')].find((item) => item.textContent === label);
}

it.each([
  { Page: LoginLogPage, access: loginLogAccess },
  { Page: OperateLogPage, access: operateLogAccess },
])('$access.prefix 仅授权列表时无详情链接，按完整 Trace ID 精确筛选', async ({ Page, access }) => {
  const permissions = ['current-user-permissions', access.prefix];
  client.setQueryData(permissions, [access.permissions.list]);
  await render(<Page {...props} />);
  expect(container.textContent).toContain(record.id);
  expect(button(record.id)).toBeUndefined();
  await update(() =>
    container.querySelector<HTMLButtonElement>('button[title^="精确筛选 Trace ID"]')!.click(),
  );
  expect(JSON.parse(api.listPage.mock.lastCall![0].filters)).toEqual([
    { field: 'traceId', type: 'string', operator: 'EQ', value: record.traceId },
  ]);
  await update(() => {
    client.setQueryData(permissions, [access.permissions.detail]);
  });
  expect(button(record.id)).toBeDefined();
});

it('跨日志定位只使用已有菜单和权限，附带来源日期，重复定位覆盖之前的条件', async () => {
  useWorkbenchStore.getState().initWorkspace('monitor', {
    id: '31',
    number: 'monitor',
    name: '运维中心',
    domainNumber: 'sys',
    icon: '',
    iconColor: '',
    seq: 1,
    description: '',
  });
  const permissions = ['current-user-permissions', operateLogAccess.prefix];
  client.setQueryData(permissions, []);
  client.setQueryData(menuQueryKeys.userByApp('monitor'), {
    routes: [
      {
        level: 1,
        number: 'operation_log',
        component: 'sys/monitor/operate-log',
        targetType: 'INTERNAL_PAGE',
      },
    ],
  });
  await render(
    <LoginLogDetailPage
      {...props}
      billId={record.id}
      context={{ createTime: record.createTime }}
    />,
  );
  expect(button('关联操作日志')).toBeUndefined();
  await update(() => {
    client.setQueryData(permissions, [operateLogAccess.permissions.list]);
  });
  await update(() => button('关联操作日志')!.click());
  const target = useWorkbenchStore
    .getState()
    .workspaces.monitor!.contentTabs.find((tab) => tab.componentKey === 'sys/monitor/operate-log')!;
  await render(<OperateLogPage {...props} context={target.context} />);
  const request = () => api.listPage.mock.lastCall![0];
  expect(request().beginTime).toBe('2025-03-07 00:00:00');
  expect(request().endTime).toBe('2025-03-07 23:59:59');
  expect(JSON.parse(request().filters)[0].value).toBe(record.traceId);
  await render(<OperateLogPage {...props} context={{ traceId: 'other', revision: 'next' }} />);
  expect(JSON.parse(request().filters)[0].value).toBe('other');
});
