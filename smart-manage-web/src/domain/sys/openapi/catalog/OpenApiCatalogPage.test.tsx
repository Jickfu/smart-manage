// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { OperationConfirmProvider } from '@/domain/common/component/OperationConfirmProvider';
import { registerPageRegistrationModules } from '@/domain/common/registry/componentRegistry';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { menuQueryKeys } from '@/domain/sys/base/menu/queryKeys';
import { useWorkbenchStore } from '@/stores/workbench';
import OpenApiCatalogPage from './OpenApiCatalogPage';
import OpenApiCatalogEditPage from './OpenApiCatalogEditPage';
import OpenApiApplicationListPage from '../application/OpenApiApplicationListPage';
import {
  openApiApplicationAccess,
  openApiCatalogAccess,
  openApiInvocationAccess,
} from '../permissions';
import registrations from '../pageRegistration';

const mocks = vi.hoisted(() => ({ grants: vi.fn(), status: vi.fn() }));
const release = {
  id: '1',
  name: '资料查询',
  apiNumber: 'items',
  apiVersion: 'v1',
  operationKey: 'items.query',
  httpMethod: 'POST',
  path: '/items',
  version: 1,
  status: 'PUBLISHED',
  registrationStatus: 'MISMATCH',
  registrationReason: '请求路径与代码注册不一致',
};
const application = { id: '9000000000000000193', number: 'erp', name: '业务系统', enabled: false };
vi.mock('../api', () => ({
  openApiPlatformApi: {
    applicationList: async () => ({ records: [application], total: 1 }),
    catalogHierarchy: async () => [],
    catalogList: async () => ({ records: [release], total: 1 }),
    catalogApplications: mocks.grants,
    catalogStatus: mocks.status,
    catalogDetail: async () => ({
      ...release,
      responseSchema: JSON.stringify({
        properties: { parent: { example: '示例值' }, empty: {}, missing: {} },
      }),
      responseExample: JSON.stringify({ parent: null, empty: '' }),
    }),
  },
}));
vi.mock('@/domain/common/component/JsonCodeEditor', () => ({ default: () => null }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ success: vi.fn() }),
}));
registerPageRegistrationModules([registrations]);
const props = {
  appNumber: 'openapi',
  tabKey: 'list',
  componentKey: 'list',
  title: '列表',
  active: true,
};
const menuKey = menuQueryKeys.userByApp('openapi');
const menu = {
  level: 1,
  number: 'openapi_invocation',
  targetType: 'INTERNAL_PAGE',
  component: componentKeys.openApiInvocation,
};
const permissions = (prefix: string) => ['current-user-permissions', prefix];
let client: QueryClient;
let root: Root;
let container: HTMLDivElement;
beforeEach(() => {
  vi.clearAllMocks();
  vi.useFakeTimers();
  installJsdomBrowserStubs();
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  client.setQueryData(permissions(openApiApplicationAccess.prefix), ['*']);
  client.setQueryData(permissions(openApiCatalogAccess.prefix), ['*']);
  client.setQueryData(permissions(openApiInvocationAccess.prefix), ['*']);
  mocks.grants.mockResolvedValue([application]);
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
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
  await act(async () => vi.advanceTimersByTimeAsync(30));
}
function render(page: React.ReactNode) {
  return update(() =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          <OperationConfirmProvider>{page}</OperationConfirmProvider>
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
}
const select = () =>
  update(() => container.querySelector<HTMLElement>('tbody tr[data-row-key]')!.click());
const button = (label: string) =>
  [...document.querySelectorAll('button')].find(
    (item) => item.textContent?.replace(/\s/g, '') === label,
  );

it('关闭仍在加载的授权清单后，下线确认须重新获取影响范围', async () => {
  mocks.grants.mockImplementationOnce(() => new Promise(() => {}));
  await render(<OpenApiCatalogPage {...props} />);
  await select();
  await update(() => button('已授权应用')!.click());
  const previous = mocks.grants.mock.calls[0]![1];
  await update(() => button('关闭')!.click());
  expect(previous.aborted).toBe(true);
  await update(() => button('下线版本')!.click());
  expect(mocks.grants).toHaveBeenCalledTimes(2);
  expect(document.body.textContent).toContain('已授权给 1 个第三方应用');
  expect(mocks.status).not.toHaveBeenCalled();
});

it('授权清单按权限和操作加载，下线前重新核对影响应用并展示已停用状态', async () => {
  client.setQueryData(permissions(openApiCatalogAccess.prefix), [
    openApiCatalogAccess.permissions.listPage,
  ]);
  client.setQueryData(permissions(openApiApplicationAccess.prefix), []);
  await render(<OpenApiCatalogPage {...props} />);
  expect(button('已授权应用')).toBeUndefined();
  await select();
  expect(mocks.grants).not.toHaveBeenCalled();
  await update(() =>
    client.setQueryData(permissions(openApiApplicationAccess.prefix), [
      openApiApplicationAccess.permissions.listPage,
    ]),
  );
  await update(() => button('已授权应用')!.click());
  expect(document.querySelector('.sm-app-modal')?.textContent).toContain('业务系统');
  await update(() => button('关闭')!.click());
  await update(() => client.setQueryData(permissions(openApiCatalogAccess.prefix), ['*']));
  mocks.grants.mockResolvedValue([{ ...application, name: '已更新系统' }]);
  await update(() => button('下线版本')!.click());
  expect(mocks.grants).toHaveBeenCalledTimes(2);
  expect(mocks.status).not.toHaveBeenCalled();
  const impact = document.querySelector('.sm-operation-confirm-description')!;
  expect(impact.textContent).toContain('已授权给 1 个第三方应用');
  expect(impact.textContent).toContain('已更新系统（erp） · 已停用');
});

it('调用记录入口校验目标菜单和权限，从两个列表打开时替换同一个页签的查询范围', async () => {
  useWorkbenchStore.getState().initWorkspace('openapi', {
    id: '31',
    number: 'openapi',
    name: '开放平台',
    domainNumber: 'sys',
    icon: 'app',
    iconColor: '',
    seq: 1,
    description: '',
  });
  const tabs = () =>
    useWorkbenchStore
      .getState()
      .workspaces.openapi!.contentTabs.filter(
        (tab) => tab.componentKey === componentKeys.openApiInvocation,
      );
  client.setQueryData(menuKey, { routes: [{ ...menu, component: 'other' }] });
  await render(<OpenApiCatalogPage {...props} />);
  expect(button('调用记录')).toBeUndefined();
  await update(() => {
    client.setQueryData(permissions(openApiInvocationAccess.prefix), []);
    client.setQueryData(menuKey, { routes: [menu] });
  });
  expect(button('调用记录')).toBeUndefined();
  await update(() =>
    client.setQueryData(permissions(openApiInvocationAccess.prefix), [
      openApiInvocationAccess.permissions.listPage,
    ]),
  );
  expect(button('调用记录')!.disabled).toBe(true);
  await select();
  await update(() => button('调用记录')!.click());
  const first = tabs()[0]!.context!;
  expect(first.operationKey).toBe(release.operationKey);
  await render(<OpenApiApplicationListPage {...props} />);
  await select();
  await update(() => button('调用记录')!.click());
  expect(tabs()).toHaveLength(1);
  const second = tabs()[0]!.context!;
  expect(second.applicationId).toBe(application.id);
  expect(second.revision).not.toBe(first.revision);
  expect(second).not.toHaveProperty('operationKey');
});

it('文档展示注册原因，已发布示例中的 null、空字符串及缺失字段分别显示', async () => {
  await render(<OpenApiCatalogEditPage {...props} billId="1" />);
  expect(container.textContent).toContain('配置不一致');
  expect(container.textContent).toContain(release.registrationReason);
  const example = (key: string) =>
    container.querySelector(`tr[data-row-key="${key}"] td:last-child`)?.textContent;
  expect(example('parent')).toBe('null');
  expect(example('empty')).toBe('""');
  expect(example('missing')).toBe('—');
});
