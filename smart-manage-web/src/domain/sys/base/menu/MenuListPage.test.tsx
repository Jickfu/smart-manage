// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider, QueryObserver } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import type { ConfirmOperation } from '@/domain/common/component/operationConfirmTypes';
import { OperationType } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { appQueryKeys } from '../app/queryKeys';
import { quickLaunchQueryKeys } from '../user/quickLaunchApi';
import { menuApi } from './api';
import { menuAccess } from './permissions';
import { menuQueryKeys } from './queryKeys';
import type { MenuTreeVO } from './types';
import MenuListPage from './MenuListPage';

const confirm = vi.hoisted(() => vi.fn<ConfirmOperation>());
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => confirm,
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ success: vi.fn(), warning: vi.fn(), fromError: vi.fn() }),
}));

const child: MenuTreeVO = {
  id: '2',
  version: 4,
  level: 1,
  parentId: '1',
  number: 'password_config',
  name: '密码策略',
  appId: '31',
  appName: '系统管理',
  childCount: 0,
  contextOnly: false,
  enabled: true,
  sort: 1,
  icon: '',
};
const group: MenuTreeVO = {
  ...child,
  id: '1',
  version: 6,
  level: 0,
  parentId: '0',
  name: '系统配置',
  number: 'system_config',
  childCount: 7,
  children: [child],
};
const rootQuery = menuQueryKeys.treeList({ type: 'root', id: '', keyword: '' });
let container: HTMLDivElement;
let root: Root;
let client: QueryClient;
const button = (label: string) =>
  [...container.querySelectorAll('button')].find(
    (element) => element.textContent?.replace(/\s/g, '') === label,
  );
const all = () => container.querySelector<HTMLInputElement>('thead input[type="checkbox"]')!;
const checkbox = (id: string) =>
  container.querySelector<HTMLInputElement>(
    'tr[data-row-key="' + id + '"] input[type="checkbox"]',
  )!;
const click = (element: HTMLElement) => act(async () => element.click());
const rerender = (context?: Record<string, string>) =>
  act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          <MenuListPage
            appNumber="base"
            componentKey="sys/base/menu"
            title="菜单"
            tabKey="menu"
            active
            context={context}
          />
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );

beforeEach(() => {
  installJsdomBrowserStubs();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  client = new QueryClient({ defaultOptions: { queries: { staleTime: Infinity, retry: false } } });
  client.setQueryData(['current-user-permissions', menuAccess.prefix], ['*']);
  client.setQueryData(menuQueryKeys.catalog(), []);
  client.setQueryData(rootQuery, [group]);
  vi.spyOn(menuApi, 'listTree').mockResolvedValue([group]);
  vi.spyOn(menuApi, 'setEnabled').mockResolvedValue('');
  vi.spyOn(menuApi, 'delete').mockResolvedValue('');
});

afterEach(async () => {
  await act(async () => root.unmount());
  container.remove();
  client.clear();
  confirm.mockReset();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

it('定位用的分组不可点选，折叠后全选和禁用只提交命中页及其版本，并刷新所有入口', async () => {
  client.setQueryData(rootQuery, [{ ...group, contextOnly: true }]);
  const dependencies = [
    menuQueryKeys.userByApp('base'),
    menuQueryKeys.detail('2'),
    appQueryKeys.domainApps(),
    quickLaunchQueryKeys.list({ scope: 'SYSTEM' }),
    quickLaunchQueryKeys.configuration({ scope: 'APPLICATION', appNumber: 'base' }),
  ];
  dependencies.forEach((queryKey) => client.setQueryData(queryKey, {}));
  await rerender();
  expect(checkbox('1').disabled).toBe(true);
  await click(checkbox('1').closest('tr')!);
  expect(button('禁用')?.disabled).toBe(true);
  await click(container.querySelector<HTMLElement>('.ant-table-row-expand-icon-expanded')!);
  await click(all());
  expect(checkbox('1').checked).toBe(false);
  await click(button('禁用')!);
  expect(menuApi.setEnabled).toHaveBeenCalledWith([{ id: '2', version: 4 }], false);
  expect(confirm).not.toHaveBeenCalled();
  for (const queryKey of dependencies)
    expect(client.getQueryState(queryKey)?.isInvalidated).toBe(true);
});

it('切换到缓存范围或总数减少时，不把旧勾选与新结果的交集继续用于命令', async () => {
  const domainQuery = menuQueryKeys.treeList({ type: 'domain', id: '5', keyword: '' });
  client.setQueryData(menuQueryKeys.catalog(), [
    { id: '5', number: 'sys', name: '系统领域', type: 'DOMAIN', children: [] },
  ]);
  client.setQueryData(rootQuery, [group, { ...child, id: '3', parentId: '0', appId: '32' }]);
  client.setQueryData(domainQuery, [group]);
  await rerender();
  await click(checkbox('2'));
  await click(checkbox('3'));
  const domain = [...container.querySelectorAll<HTMLElement>('.ant-tree-title')].find(
    (node) => node.textContent === '系统领域',
  );
  await click(domain!);
  expect(menuApi.listTree).not.toHaveBeenCalled();
  expect(checkbox('2').checked).toBe(false);
  expect(button('禁用')?.disabled).toBe(true);

  await click(all());
  expect(checkbox('2').checked).toBe(true);
  await act(async () => {
    client.setQueryData(domainQuery, [{ ...group, contextOnly: true }]);
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(checkbox('1').disabled).toBe(true);
  expect(checkbox('2').checked).toBe(false);
  expect(button('禁用')?.disabled).toBe(true);
});

it.each([
  { label: '快速发起', queryKey: quickLaunchQueryKeys.list({ scope: 'SYSTEM' }) },
  { label: '目标菜单详情', queryKey: menuQueryKeys.detail(child.id) },
])('禁用期间$label仍在首次加载时，用新的请求替换旧结果', async ({ queryKey }) => {
  let resolvePrevious!: (result: string) => void;
  const previous = new Promise<string>((resolve) => {
    resolvePrevious = resolve;
  });
  const queryFn = vi
    .fn<() => Promise<string>>()
    .mockReturnValueOnce(previous)
    .mockResolvedValue('最新入口');
  const observer = new QueryObserver(client, { queryKey, queryFn });
  const unsubscribe = observer.subscribe(() => undefined);
  try {
    await rerender();
    await click(checkbox('2'));
    await click(button('禁用')!);
    resolvePrevious('原始入口');
    await previous;
    expect(queryFn).toHaveBeenCalledTimes(2);
    expect(client.getQueryData(queryKey)).toBe('最新入口');
  } finally {
    unsubscribe();
  }
});

it('禁用命中分组提示完整子页数，后台更新不能改写已确认的版本', async () => {
  await rerender();
  await click(checkbox('1'));
  await click(button('禁用')!);
  const confirmation = confirm.mock.calls[0]![0];
  expect(confirmation.description).toContain('系统管理 / system_config');
  expect(confirmation.description).toContain('7 个子页面');
  expect(menuApi.setEnabled).not.toHaveBeenCalled();
  client.setQueryData(rootQuery, [{ ...group, version: 7 }]);
  await act(async () => {
    await confirmation.onConfirm!();
  });
  expect(menuApi.setEnabled).toHaveBeenCalledWith([{ id: '1', version: 6 }], false);
});

it('跨页删除只处理明确选中的页面和分组，先子后父，保留各自版本', async () => {
  const pages = Array.from({ length: 20 }, (_, index) => ({
    ...child,
    id: String(index + 3),
    parentId: '0',
    number: 'page_' + index,
  }));
  client.setQueryData(rootQuery, [group, ...pages]);
  await rerender();
  await click(checkbox('1'));
  await click(checkbox('2'));
  await click(container.querySelector<HTMLElement>('.ant-pagination-item-2 a')!);
  await click(checkbox('22'));
  await click(button('删除')!);
  const confirmation = confirm.mock.calls[0]![0];
  expect(confirmation.description).toContain('共 3 项');
  await act(async () => {
    await confirmation.onConfirm!();
  });
  expect(vi.mocked(menuApi.delete).mock.calls).toEqual([
    [{ id: '2', version: 4 }],
    [{ id: '22', version: 4 }],
    [{ id: '1', version: 6 }],
  ]);
});

it('查询者仅看到编码文本，详情权限只打开查看页，功能定位可以清除和重复进入', async () => {
  const openBillTab = vi
    .spyOn(useWorkbenchStore.getState(), 'openBillTab')
    .mockReturnValue('opened');
  const permissions = ['current-user-permissions', menuAccess.prefix];
  client.setQueryData(permissions, [menuAccess.permissions.list]);
  await rerender();
  expect(container.textContent).toContain('password_config');
  expect(button('password_config')).toBeUndefined();
  client.setQueryData(permissions, [menuAccess.permissions.list, menuAccess.permissions.detail]);
  const context = { featureId: '51', featureName: '密码策略', revision: '1' };
  await rerender(context);
  expect(menuApi.listTree).toHaveBeenCalledWith(expect.objectContaining({ featureId: '51' }));
  expect(container.textContent).toContain('所属功能：密码策略');
  await click(
    container.querySelector<HTMLElement>('.sm-list-filter-summary-tag .ant-tag-close-icon')!,
  );
  expect(container.textContent).not.toContain('所属功能：密码策略');
  await click(button('password_config')!);
  expect(openBillTab).toHaveBeenCalledWith('base', 'sys/base/menu/edit', '2', OperationType.VIEW);
  await rerender({ ...context, featureId: '52', revision: '2' });
  expect(menuApi.listTree).toHaveBeenCalledWith(expect.objectContaining({ featureId: '52' }));
});
