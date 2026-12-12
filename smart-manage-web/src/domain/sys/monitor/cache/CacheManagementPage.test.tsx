// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { expect, it, vi } from 'vitest';
import ListPage from '@/domain/common/page/list/ListPage';
import { cacheApi } from './api';
import CacheManagementPage from './CacheManagementPage';

const mocks = vi.hoisted(() => ({
  confirm: vi.fn(),
  success: vi.fn(),
  records: Array.from({ length: 101 }, (_, index) => ({
    identity: String(index),
    cacheName: 'entries',
    key: `entries:${index}`,
    storage: 'REDIS',
  })),
}));
vi.mock('./api', () => ({ cacheApi: { scopeTree: async () => [], delete: vi.fn(async () => 1) } }));
vi.mock('@/domain/common/page/list/ListPage', () => ({ default: vi.fn(() => null) }));
vi.mock('@/domain/common/page/list/useListPageQuery', () => ({
  useListPageQuery: () => ({
    records: mocks.records,
    query: { isLoading: false },
    selectionScope: { key: 'scope', total: 101, blocked: false, updatedAt: 1 },
  }),
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ success: mocks.success }),
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => mocks.confirm,
}));
vi.mock('@/domain/common/page/access/usePermissionAccess', () => ({
  usePermissionAccess: () => ({ can: () => true }),
}));

it('缓存删除限制选择数量，过期条目不计入实际删除数量', async () => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  const root = createRoot(document.createElement('div'));
  const client = new QueryClient();
  const list = () => vi.mocked(ListPage).mock.lastCall![0];
  const remove = () => {
    const item = list().toolbarActions!.find((entry) => entry.key === 'delete');
    if (!item?.key) throw new Error('缺少删除命令');
    return item;
  };
  const select = async (count: number) => {
    await act(async () =>
      list().onSelectChange!(mocks.records.slice(0, count).map((row) => row.identity)),
    );
  };
  try {
    await act(async () =>
      root.render(
        <QueryClientProvider client={client}>
          <CacheManagementPage
            appNumber="monitor"
            tabKey="cache"
            componentKey="cache"
            title="缓存管理"
            active
          />
        </QueryClientProvider>,
      ),
    );
    await select(101);
    expect(remove().disabled).toBe(true);
    expect(list().tableNotice?.title).toContain('单次最多选择 100 项');
    await select(100);
    expect(remove().disabled).toBe(false);
    expect(list().tableNotice).toBeUndefined();
    await select(2);
    await act(async () => remove().onClick());
    await act(async () => mocks.confirm.mock.calls[0]![0].onConfirm());
    expect(cacheApi.delete).toHaveBeenCalledOnce();
    expect(vi.mocked(cacheApi.delete).mock.calls[0]![0]).toEqual([
      { storage: 'REDIS', cacheName: 'entries', key: 'entries:0' },
      { storage: 'REDIS', cacheName: 'entries', key: 'entries:1' },
    ]);
    expect(mocks.success).toHaveBeenCalledWith('已删除 1 个缓存条目');
    expect(list().selectedRowKeys).toEqual([]);
  } finally {
    await act(async () => root.unmount());
    client.clear();
    vi.unstubAllGlobals();
  }
});
