// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { act, type ReactNode } from 'react';
import { createRoot } from 'react-dom/client';
import { expect, it, vi } from 'vitest';
import PermissionListPage from './PermissionListPage';
import { permissionApi } from './api';
import { permissionAccess } from './permissions';
import { permissionQueryKeys } from './queryKeys';

vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));
vi.mock('./usePermissionDeleteMutation', () => ({
  usePermissionDeleteMutation: () => ({ isPending: false }),
}));
vi.mock('./PermissionEditPage', () => ({ default: () => null }));
vi.mock('./PermissionUsageModal', () => ({ default: () => null }));
vi.mock('@/domain/common/page/list/ListTree', () => ({
  default: (props: { selectedKeys: string[]; onSelect: (keys: string[]) => void }) => (
    <button id="feature" onClick={() => props.onSelect(['feature:21'])}>
      {props.selectedKeys[0]}
    </button>
  ),
}));
// 保留真实列表查询与跨页选择，只替换列表的展示部分。
vi.mock('@/domain/common/page/list/ListPage', () => ({
  default: (props: {
    treePanel: ReactNode;
    pageNum: number;
    selectedRowKeys: string[];
    onSelectChange: (keys: string[]) => void;
    onPageChange: (page: number, size: number) => void;
    onRefresh: () => void;
  }) => (
    <>
      {props.treePanel}
      <button id="page" onClick={() => props.onPageChange(2, 20)}>
        {props.pageNum}
      </button>
      <button id="select" onClick={() => props.onSelectChange(['42'])}>
        {props.selectedRowKeys.length}
      </button>
      <button id="refresh" onClick={props.onRefresh}>
        刷新
      </button>
    </>
  ),
}));

it('显式定位支持隐藏功能，切换到目录后失效回退全部权限并清空勾选', async () => {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  client.setQueryData(['current-user-permissions', permissionAccess.prefix], ['*']);
  const app = {
    domainId: '2',
    domainName: '领域',
    appId: '11',
    appName: '应用',
    appNumber: 'test',
  };
  const catalog = [app, { ...app, featureId: '21', featureName: '功能' }];
  client.setQueryData(permissionQueryKeys.catalog(), catalog);
  const catalogApi = vi.spyOn(permissionApi, 'catalog').mockResolvedValue(catalog);
  const list = vi
    .spyOn(permissionApi, 'listPage')
    .mockImplementation(async ({ pageNum, pageSize }) => ({
      records: [
        {
          ...app,
          id: '42',
          number: 'test:view',
          name: '查看',
          source: 'CUSTOM' as const,
          administratorOnly: false,
        },
      ],
      pageNum,
      pageSize,
      total: 40,
    }));
  const container = document.createElement('div');
  const root = createRoot(container);
  const button = (id: string) => container.querySelector<HTMLButtonElement>('#' + id)!;
  const click = async (id: string) => {
    await act(async () => button(id).click());
    await act(async () => new Promise<void>((resolve) => setTimeout(resolve, 0)));
  };
  try {
    await act(async () =>
      root.render(
        <QueryClientProvider client={client}>
          <PermissionListPage
            appNumber="base"
            tabKey="permissions"
            componentKey="permission"
            context={{ featureId: '22', featureName: '隐藏功能', revision: '1' }}
            title="权限定义"
            active
          />
        </QueryClientProvider>,
      ),
    );
    expect(list).toHaveBeenLastCalledWith(expect.objectContaining({ pageNum: 1, featureId: '22' }));
    await click('feature');
    await click('page');
    await click('select');
    catalogApi.mockRejectedValueOnce(new Error('目录暂不可用'));
    await click('refresh');
    expect(button('feature').textContent).toBe('feature:21');
    expect(button('page').textContent).toBe('2');
    expect(button('select').textContent).toBe('1');
    expect(list).toHaveBeenLastCalledWith(expect.objectContaining({ pageNum: 2, featureId: '21' }));

    catalogApi.mockResolvedValue([app]);
    await click('refresh');
    expect(button('feature').textContent).toBe('all');
    expect(button('page').textContent).toBe('1');
    expect(button('select').textContent).toBe('0');
    expect(list).toHaveBeenLastCalledWith(expect.objectContaining({ pageNum: 1 }));
    expect(list.mock.lastCall![0]).not.toHaveProperty('featureId');
  } finally {
    await act(async () => root.unmount());
    client.clear();
    vi.restoreAllMocks();
  }
});
