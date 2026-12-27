// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { registerPageRegistrationModules } from '@/domain/common/registry/componentRegistry';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { menuQueryKeys } from '@/domain/sys/base/menu/queryKeys';
import { useWorkbenchStore } from '@/stores/workbench';
import OpenApiApplicationListPage from './OpenApiApplicationListPage';
import { openApiApplicationAccess, openApiInvocationAccess } from '../permissions';
import registrations from '../pageRegistration';

const mocks = vi.hoisted(() => ({ list: vi.fn() }));
vi.mock('../api', () => ({ openApiPlatformApi: { applicationList: mocks.list } }));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));
registerPageRegistrationModules([registrations]);

const permissionKey = ['current-user-permissions', openApiInvocationAccess.prefix];
const app = {
  id: '9000000000000000020',
  name: '仓储系统',
  number: 'WMS',
  enabled: true,
  validCredentialCount: 2,
  expiringCredentialCount: 1,
  grantCount: 3,
  availableGrantCount: 0,
  lastUsedAt: '2026-12-24 10:00:00',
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
  client.setQueryData(
    ['current-user-permissions', openApiApplicationAccess.prefix],
    [openApiApplicationAccess.permissions.listPage, openApiApplicationAccess.permissions.save],
  );
  client.setQueryData(permissionKey, []);
  client.setQueryData(menuQueryKeys.userByApp('openapi'), {
    routes: [
      {
        level: 1,
        number: 'openapi_invocation',
        targetType: 'INTERNAL_PAGE',
        component: componentKeys.openApiInvocation,
      },
    ],
  });
  mocks.list.mockResolvedValue({
    records: [
      app,
      {
        ...app,
        id: '9000000000000000021',
        number: 'WMS2',
        validCredentialCount: 0,
        expiringCredentialCount: 0,
        grantCount: 0,
      },
    ],
    total: 2,
  });
  useWorkbenchStore.getState().initWorkspace('openapi', {
    id: '32',
    number: 'openapi',
    name: '开放平台',
    domainNumber: 'sys',
    icon: 'app',
    iconColor: '',
    seq: 1,
    description: '',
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
  await act(async () => {
    action();
  });
  await act(async () => vi.advanceTimersByTimeAsync(10));
}

it('展示凭据和授权摘要，拥有监控权限并单选应用时按精确 ID 打开调用记录', async () => {
  await update(() =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          <OpenApiApplicationListPage
            appNumber="openapi"
            componentKey="sys/openapi/application"
            title="第三方应用"
            tabKey="application-list"
            active
          />
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
  expect(container.textContent).toContain('1 个 7 天内到期');
  expect(container.textContent).toContain('0 个可用');
  expect(container.textContent).toContain(app.lastUsedAt);
  expect(container.textContent).toContain('无有效凭据');
  expect(container.textContent).toContain('未授权');
  expect(
    [...container.querySelectorAll('button')].map((item) => item.textContent?.replace(/\s/g, '')),
  ).not.toContain('新增');
  expect([...container.querySelectorAll('button')].map((item) => item.textContent)).not.toContain(
    app.number,
  );
  const button = () =>
    [...container.querySelectorAll('button')].find((element) => element.textContent === '调用记录');
  expect(button()).toBeUndefined();
  await update(() =>
    client.setQueryData(permissionKey, [openApiInvocationAccess.permissions.listPage]),
  );
  expect(button()!.disabled).toBe(true);
  const select = (index: number) =>
    update(() => container.querySelectorAll<HTMLElement>('tbody tr[data-row-key]')[index]!.click());
  await select(0);
  expect(button()!.disabled).toBe(false);
  await select(1);
  expect(button()!.disabled).toBe(true);
  await select(1);
  await update(() => button()!.click());
  const invocation = useWorkbenchStore
    .getState()
    .workspaces.openapi!.contentTabs.find(
      (tab) => tab.componentKey === componentKeys.openApiInvocation,
    );
  expect(invocation?.context).toMatchObject({
    applicationId: app.id,
    scopeLabel: '仓储系统（WMS）',
  });
});
