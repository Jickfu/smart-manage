// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { OperationType } from '@/domain/common/page/types';
import * as registry from '@/domain/common/registry/menuEntries';
import { menuApi } from './api';
import { menuAccess } from './permissions';
import { menuQueryKeys } from './queryKeys';
import { menuSelectors } from './menuSelectors';
import MenuEditPage from './MenuEditPage';

const dialog = vi.hoisted(() => ({
  afterSave: vi.fn(),
  select: vi.fn<(label: string) => { id: string; featureKey?: string }>(),
}));
vi.mock('@/domain/common/page/edit/useEditSavePostCommit', () => ({
  useEditSavePostCommit: () => ({ isAddNew: false, afterSave: dialog.afterSave }),
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ warning: vi.fn(), error: vi.fn(), fromError: vi.fn() }),
}));
vi.mock('@/domain/common/component/RefSelector', () => ({
  default: ({
    modalTitle,
    disabled,
    onChange,
    value,
    selectorKey,
  }: {
    modalTitle: string;
    disabled: boolean;
    onChange: (next: { id: string }) => void;
    value?: { id: string };
    selectorKey: string[];
  }) => (
    <button
      type="button"
      aria-label={modalTitle}
      disabled={disabled}
      data-query={JSON.stringify(selectorKey)}
      onClick={() => onChange(dialog.select(modalTitle))}
    >
      {value?.id}
    </button>
  ),
}));

let container: HTMLDivElement;
let root: Root;
let client: QueryClient;
const detail = {
  id: '1',
  name: '菜单',
  number: 'menu',
  version: 1,
  level: 1,
  app: { id: '5' },
  feature: { id: '51', featureKey: 'sys/base/menu' },
  permission: { id: '511' },
  targetType: 'INTERNAL_PAGE',
  component: 'sys/base/menu',
  path: '/sys/base/menu',
};
const field = (label: string) =>
  container.querySelector<HTMLButtonElement>('button[aria-label="' + label + '"]')!;
const path = () => container.querySelector<HTMLInputElement>('input[id$="_path"]')!;
const save = () =>
  [...container.querySelectorAll('button')].find(
    (element) => element.textContent?.replace(/\s/g, '') === '保存',
  );
const renderPage = (permissions = ['*']) => {
  client.setQueryData(['current-user-permissions', menuAccess.prefix], permissions);
  return act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          <MenuEditPage
            appNumber="base"
            tabKey="menu"
            componentKey="menu"
            title="菜单"
            billId="1"
            active
            operationType={OperationType.EDIT}
          />
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
};

beforeEach(() => {
  installJsdomBrowserStubs();
  client = new QueryClient({ defaultOptions: { queries: { staleTime: Infinity } } });
  client.setQueryData(menuQueryKeys.detail('1'), detail);
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  dialog.select.mockImplementation((label) =>
    label === '选择应用' ? { id: '6' } : detail.feature,
  );
  vi.spyOn(menuApi, 'save').mockResolvedValue('1');
  vi.spyOn(registry, 'getMenuEntries').mockImplementation((featureKey) =>
    featureKey === 'sys/base/menu'
      ? [{ title: '菜单', componentKey: 'sys/base/menu', path: '/sys/base/menu', pageType: 'LIST' }]
      : [
          {
            title: '密码策略',
            componentKey: 'sys/base/password-config',
            path: '/sys/base/password-config',
            pageType: 'EDIT',
          },
        ],
  );
});

afterEach(async () => {
  await act(async () => root.unmount());
  container.remove();
  client.clear();
  dialog.select.mockReset();
  dialog.afterSave.mockReset();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

it('重选同一功能保留权限，跨应用时清空功能、路径和组件并停用权限选择', async () => {
  await renderPage();
  expect(field('选择权限').textContent).toBe('511');
  await act(async () => field('选择功能').click());
  expect(field('选择权限').textContent).toBe('511');
  expect(path().value).toBe('/sys/base/menu');
  await act(async () => field('选择应用').click());
  expect(field('选择功能').textContent).toBe('');
  expect(field('选择权限').textContent).toBe('');
  expect(field('选择权限').disabled).toBe(true);
  expect(JSON.parse(field('选择权限').dataset.query!)).toEqual(['sys-perm-menu', '6', null, false]);
  expect(path().value).toBe('');
  expect(container.textContent).not.toContain('sys/base/menu');
});

it('切换功能清空旧权限，并按唯一独立入口带出只读路径和新的组件键', async () => {
  await renderPage();
  dialog.select
    .mockReturnValueOnce({ id: '52', featureKey: 'sys/base/password-config' })
    .mockReturnValueOnce({ id: '521' });
  await act(async () => field('选择功能').click());
  expect(field('选择权限').textContent).toBe('');
  expect(path().value).toBe('/sys/base/password-config');
  expect(path().disabled).toBe(true);
  await act(async () => field('选择权限').click());
  await act(async () => save()!.click());
  expect(menuApi.save).toHaveBeenCalledWith(
    expect.objectContaining({
      version: 1,
      appId: '5',
      featureId: '52',
      permissionId: '521',
      component: 'sys/base/password-config',
      path: '/sys/base/password-config',
    }),
  );
});

it('发布的单据可在菜单编辑器中回显和重新选择，独立入口仅使用列表键', async () => {
  vi.mocked(registry.getMenuEntries).mockRestore();
  const feature = {
    id: '55',
    featureKey: 'demo/office/travel',
    billObjectKey: 'demo.office.travel',
    billName: '出差申请',
  };
  client.setQueryData(menuQueryKeys.detail('1'), {
    ...detail,
    feature,
    component: feature.featureKey,
    path: '/' + feature.featureKey,
  });
  await renderPage();
  expect(container.textContent).not.toContain('没有可独立打开');
  expect(path().value).toBe('/demo/office/travel');
  const next = {
    ...feature,
    id: '57',
    featureKey: 'demo/office/expense',
    billObjectKey: 'demo.office.expense',
    billName: '差旅报销',
  };
  dialog.select.mockReturnValueOnce(next).mockReturnValueOnce({ id: '571' });
  await act(async () => field('选择功能').click());
  expect(path().value).toBe('/demo/office/expense');
  await act(async () => field('选择权限').click());
  await act(async () => save()!.click());
  expect(menuApi.save).toHaveBeenCalledWith(
    expect.objectContaining({
      featureId: '57',
      component: next.featureKey,
      path: '/' + next.featureKey,
    }),
  );
});

it('既有未知组件按原值回显并阻止保存，不能静默替换为同功能唯一候选', async () => {
  client.setQueryData(menuQueryKeys.detail('1'), {
    ...detail,
    component: 'unknown',
    path: '/unknown',
  });
  await renderPage();
  expect(container.textContent).toContain('原组件“unknown”');
  expect(path().value).toBe('/unknown');
  await act(async () => save()!.click());
  expect(menuApi.save).not.toHaveBeenCalled();
  expect(container.textContent).toContain('请选择当前功能的可用页面');
});

it('有详情无保存权限时完整只读，不调用任何维护候选接口', async () => {
  const candidates = [
    vi.spyOn(menuApi, 'appOptions'),
    vi.spyOn(menuApi, 'featureOptions'),
    vi.spyOn(menuApi, 'permissionOptions'),
    vi.spyOn(menuApi, 'parentOptions'),
  ];
  await renderPage([menuAccess.permissions.detail]);
  expect(save()).toBeUndefined();
  expect(field('选择应用').disabled).toBe(true);
  expect(field('选择功能').disabled).toBe(true);
  expect(path().value).toBe('/sys/base/menu');
  candidates.forEach((request) => expect(request).not.toHaveBeenCalled());
});

it('菜单维护分页查询限制应用，排除自身并区分应用和功能两级入口权限', async () => {
  const params = { keyword: '查询', pageNum: 2, pageSize: 20 };
  const response = { ...params, records: [], total: 0 };
  const apps = vi.spyOn(menuApi, 'appOptions').mockResolvedValue(response);
  const features = vi.spyOn(menuApi, 'featureOptions').mockResolvedValue(response);
  const permissions = vi.spyOn(menuApi, 'permissionOptions').mockResolvedValue(response);
  const parents = vi.spyOn(menuApi, 'parentOptions').mockResolvedValue(response);
  const page = menuSelectors('1', '5', '51', false);
  const group = menuSelectors('1', '5', undefined, true);
  await Promise.all(
    [page.app, page.feature, page.permission, page.parent, group.permission].map((selector) =>
      selector.fetchFn(params),
    ),
  );
  expect(apps).toHaveBeenCalledWith(params);
  expect(features).toHaveBeenCalledWith({ ...params, appId: '5' });
  expect(permissions).toHaveBeenCalledWith({ ...params, appId: '5', featureId: '51' });
  expect(permissions).toHaveBeenCalledWith({ ...params, appId: '5', appLevel: true });
  expect(parents).toHaveBeenCalledWith({ ...params, appId: '5', excludeId: '1' });
});
