// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { registerPageRegistrationModules } from '@/domain/common/registry/componentRegistry';
import { useWorkbenchStore } from '@/stores/workbench';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import * as apps from '../app/api';
import { menuApi } from '../menu/api';
import menuPages from '../menu/pageRegistration';
import { menuAccess } from '../menu/permissions';
import { menuQueryKeys } from '../menu/queryKeys';
import { permissionApi } from '../permission/api';
import permissionPages from '../permission/pageRegistration';
import { permissionAccess } from '../permission/permissions';
import { permissionQueryKeys } from '../permission/queryKeys';
import { roleQueryKeys } from '../role/queryKeys';
import { sysParamQueryKeys } from '../sysParam/queryKeys';
import FeatureListPage from './FeatureListPage';
import { featureApi } from './api';
import { featureAccess } from './permissions';
import type { FeatureVO } from './types';

vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ success: vi.fn(), warning: vi.fn(), fromError: vi.fn() }),
}));
registerPageRegistrationModules([menuPages, permissionPages]);

const feature: FeatureVO = {
  id: '450000000000000009',
  featureKey: 'sys/base/menu',
  version: 2,
  domainId: '1',
  domainName: '系统',
  appId: '31',
  appName: '系统管理',
  name: '菜单管理',
  defaultName: '菜单管理',
  defaultSeq: 70,
  seq: 70,
  visible: false,
  source: 'SYSTEM',
};
const menu = {
  id: '42',
  level: 1,
  version: 0,
  parentId: '0',
  featureId: feature.id,
  appId: '31',
  number: 'menu',
  name: '菜单入口',
  appName: '系统管理',
  component: feature.featureKey,
  targetType: 'INTERNAL_PAGE' as const,
  path: '/sys/base/menu',
  enabled: false,
  sort: 0,
  contextOnly: false,
  childCount: 0,
  icon: '',
};
const permissions = featureAccess.permissions;
let client: QueryClient;
let root: Root;
let container: HTMLDivElement;

beforeEach(() => {
  installJsdomBrowserStubs();
  vi.useFakeTimers();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  client.setQueryData(['current-user-permissions', menuAccess.prefix], []);
  client.setQueryData(['current-user-permissions', permissionAccess.prefix], []);
  vi.spyOn(apps, 'fetchAppsAll').mockRejectedValue(new Error('无应用管理权限'));
  vi.spyOn(featureApi, 'catalog').mockResolvedValue([feature]);
  vi.spyOn(featureApi, 'listPage').mockResolvedValue({
    pageNum: 1,
    pageSize: 20,
    records: [feature],
    total: 1,
  });
  vi.spyOn(featureApi, 'detail').mockResolvedValue(feature);
  vi.spyOn(featureApi, 'dataObjects').mockResolvedValue([]);
  vi.spyOn(featureApi, 'save').mockResolvedValue('');
  vi.spyOn(menuApi, 'listTree').mockResolvedValue([
    menu,
    {
      ...menu,
      id: '10',
      level: 0,
      name: '停用分组',
      children: [
        { ...menu, id: '43', parentId: '10', enabled: true, component: 'sys/base/permission' },
      ],
    },
  ]);
  vi.spyOn(permissionApi, 'listPage').mockImplementation(async ({ pageNum, pageSize }) => ({
    pageNum,
    pageSize,
    total: 6,
    records: Array.from({ length: pageNum === 1 ? 5 : 1 }, (_, index) => ({
      id: String(index),
      name: '权限' + pageNum + index,
      number: 'number' + index,
      appId: '31',
      appName: '系统管理',
      administratorOnly: false,
      source: 'SYSTEM' as const,
    })),
  }));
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
  await act(async () => vi.advanceTimersByTimeAsync(30));
}

function render(grants: string[]) {
  client.setQueryData(['current-user-permissions', featureAccess.prefix], grants);
  return update(() =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          <FeatureListPage
            appNumber="base"
            tabKey="features"
            componentKey="sys/base/feature"
            active
            title="功能"
          />
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
}
function control(label: string) {
  return [...document.querySelectorAll<HTMLElement>('button, [role="tab"]')].find(
    (item) => item.textContent?.replace(/\s/g, '') === label,
  );
}
const click = (label: string) => update(() => control(label)!.click());

it('功能列表独立授权，只有列表权限时功能键为普通文本，刷新同步左树', async () => {
  await render([permissions.list]);
  expect(apps.fetchAppsAll).not.toHaveBeenCalled();
  expect(container.textContent).toContain(feature.featureKey);
  expect(control(feature.featureKey)).toBeUndefined();
  await click('刷新');
  expect(featureApi.catalog).toHaveBeenCalledTimes(2);
  expect(featureApi.listPage).toHaveBeenCalledTimes(2);
  expect(featureApi.detail).not.toHaveBeenCalled();
});

it('仅授予详情时表单只读，只显示注册页面，不请求无权查询的关联资源', async () => {
  await render([permissions.list, permissions.detail]);
  await click(feature.featureKey);
  expect(
    document.querySelector<HTMLInputElement>('input[placeholder="留空使用默认名称"]')!.disabled,
  ).toBe(true);
  expect(control('保存')).toBeUndefined();
  expect(control('注册页面（2）')).toBeDefined();
  expect(document.body.textContent).toContain('sys/base/menu/edit');
  expect(menuApi.listTree).not.toHaveBeenCalled();
  expect(permissionApi.listPage).not.toHaveBeenCalled();
  expect(featureApi.dataObjects).not.toHaveBeenCalled();
});

it('已发布单据展示列表和编辑页，菜单诊断核对列表路径', async () => {
  const bill = {
    ...feature,
    source: 'PLUGIN' as const,
    featureKey: 'sys/base/test_bill',
    billObjectKey: 'sys.base.test_bill',
    billName: '已发布单据',
  };
  vi.mocked(featureApi.listPage).mockResolvedValue({
    pageNum: 1,
    pageSize: 20,
    records: [bill],
    total: 1,
  });
  vi.mocked(featureApi.detail).mockResolvedValue(bill);
  const target = { ...menu, component: bill.featureKey, path: '/' + bill.featureKey };
  vi.mocked(menuApi.listTree).mockResolvedValue([
    target,
    { ...target, id: '43', path: '/changed' },
  ]);
  client.setQueryData(
    ['current-user-permissions', menuAccess.prefix],
    [menuAccess.permissions.list],
  );
  await render([permissions.list, permissions.detail]);
  await click(bill.featureKey);
  await update(() => {});
  expect(control('关联菜单（2）·异常1')).toBeDefined();
  expect(document.body.textContent).toContain('单据路径与发布信息不一致');
  await click('注册页面（2）');
  expect(document.body.textContent).toContain('sys/base/test_bill/edit');
  expect(document.body.textContent).toContain('已发布单据');
});

it('定位当前功能须有对应入口，统计停用菜单、标出错配组件，权限分页读取', async () => {
  useWorkbenchStore.getState().initWorkspace('base', {
    id: '31',
    number: 'base',
    name: '系统管理',
    domainNumber: 'sys',
    icon: '',
    iconColor: '',
    seq: 1,
    description: '',
  });
  client.setQueryData(
    ['current-user-permissions', menuAccess.prefix],
    [menuAccess.permissions.list],
  );
  client.setQueryData(
    ['current-user-permissions', permissionAccess.prefix],
    [permissionAccess.permissions.list],
  );
  client.setQueryData(menuQueryKeys.userByApp('base'), { routes: [{ ...menu, enabled: true }] });
  await render([permissions.list, permissions.detail]);
  await click(feature.featureKey);
  await update(() => {});
  expect(menuApi.listTree).toHaveBeenCalledWith({ featureId: feature.id });
  expect(control('关联菜单（2）·异常1')).toBeDefined();
  expect(document.body.textContent).toContain('分组停用');
  expect(document.body.textContent).toContain('页面归属其他功能');
  await click('关联权限（6）');
  expect(control('定位到权限定义')).toBeUndefined();
  await update(() =>
    document
      .querySelector<HTMLElement>('[role="tabpanel"] .ant-pagination-item-2 [role="button"]')!
      .click(),
  );
  expect(permissionApi.listPage).toHaveBeenCalledWith({
    featureId: feature.id,
    pageNum: 2,
    pageSize: 5,
  });
  await update(() => {
    client.setQueryData(
      permissionQueryKeys.list({ featureId: feature.id, pageNum: 2, pageSize: 5 }),
      {
        records: [],
        total: 5,
        pageNum: 2,
        pageSize: 5,
      },
    );
  });
  expect(document.body.textContent).toContain('权限10');
  await click('关联菜单（2）·异常1');
  await click('定位到菜单管理');
  const tab = useWorkbenchStore
    .getState()
    .workspaces.base!.contentTabs.find((tab) => tab.componentKey === 'sys/base/menu');
  expect(tab?.context).toMatchObject({ featureId: feature.id, featureName: feature.name });
});

it('管理员按需查询数据对象，保存同时失效各使用方缓存', async () => {
  const dependencies = [
    permissionQueryKeys.catalog(),
    roleQueryKeys.permissionWorkspace('1'),
    menuQueryKeys.detail('2'),
    sysParamQueryKeys.directory(),
    ['ref-selector', ['sys-menu-feature', feature.appId], 1],
  ];
  for (const key of dependencies) client.setQueryData(key, []);
  await render(['*']);
  await click(feature.featureKey);
  expect(featureApi.dataObjects).not.toHaveBeenCalled();
  await click('关联数据对象');
  expect(featureApi.dataObjects).toHaveBeenCalledWith(feature.id);
  await click('保存');
  expect(featureApi.save).toHaveBeenCalledWith(
    expect.objectContaining({ id: feature.id, version: feature.version }),
  );
  for (const key of dependencies) expect(client.getQueryState(key)?.isInvalidated).toBe(true);
});
