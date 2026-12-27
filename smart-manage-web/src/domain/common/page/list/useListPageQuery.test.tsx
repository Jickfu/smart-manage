// @vitest-environment jsdom
import { act, createRef, useImperativeHandle } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClientProvider } from '@tanstack/react-query';
import { afterEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import { createQueryFeedbackRuntime } from '@/api/queryErrorFeedback';
import type { ListFilterCondition } from './listQuery';
import { useListPageQuery, type ListPageQueryParams } from './useListPageQuery';
import { useListSelection } from './useListSelection';

const queryKey = ['test-list'];
const list = createRef<ReturnType<typeof useListPageQuery<number>>>();
const selection = createRef<ReturnType<typeof useListSelection<{ id: string }>>>();
const { queryClient: client } = createQueryFeedbackRuntime();
client.setDefaultOptions({ queries: { ...client.getDefaultOptions().queries, retry: false } });
let root: ReturnType<typeof createRoot>;

async function renderList(total: number, initialColumnFilters?: () => ListFilterCondition[]) {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  const queryFn = vi.fn(async ({ pageNum, pageSize }: ListPageQueryParams) => {
    const start = (pageNum - 1) * pageSize;
    const records = Array.from({ length: total }, (_, index) => index + 1).slice(
      start,
      start + pageSize,
    );
    return { pageNum, pageSize, total, records };
  });
  function TestList() {
    const result = useListPageQuery({ queryKey, queryFn, initialColumnFilters });
    const selected = useListSelection(
      result.records.map((value) => ({ id: String(value) })),
      result.selectionScope,
    );
    useImperativeHandle(list, () => result);
    useImperativeHandle(selection, () => selected);
    return null;
  }
  root = createRoot(document.createElement('div'));
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <TestList />
      </QueryClientProvider>,
    ),
  );
  return {
    queryFn,
    updateTotal: (nextTotal: number, refresh = true) => {
      total = nextTotal;
      return refresh ? client.invalidateQueries({ queryKey }) : Promise.resolve();
    },
  };
}

afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  vi.unstubAllGlobals();
});

async function expectPage(pageNum: number, total: number, count: number) {
  await vi.waitFor(async () => {
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
    expect(list.current?.query.isSuccess).toBe(true);
    expect(list.current?.query.isFetching).toBe(false);
    expect(list.current?.pageNum).toBe(pageNum);
    expect(list.current?.total).toBe(total);
    expect(list.current?.records).toHaveLength(count);
  });
}

it('分页查询显式标记列表，保存后的刷新可与普通详情首查区分', async () => {
  await renderList(21);
  await expectPage(1, 21, 20);
  const active = client.getQueryCache().findAll({ queryKey, type: 'active' });
  expect(active).toHaveLength(1);
  expect(active[0]?.meta).toMatchObject({ errorPresentation: 'local-initial', listPage: true });
});

it('默认筛选同步到首个请求和表头，清空后翻页不再恢复', async () => {
  const filters: ListFilterCondition[] = [
    { field: 'enabled', type: 'boolean', operator: 'IN', values: [true] },
  ];
  const initialize = vi.fn(() => filters);
  const { queryFn } = await renderList(21, initialize);
  await expectPage(1, 21, 20);
  expect(list.current!.columnQueryProps.columnFilters).toEqual(filters);
  const filteredKey = list.current!.selectionScope.key;
  await act(async () => list.current!.onColumnFiltersChange([]));
  await expectPage(1, 21, 20);
  const clearedKey = list.current!.selectionScope.key;
  expect(clearedKey).not.toBe(filteredKey);
  await act(async () => list.current!.onPageChange(2, 20));
  await expectPage(2, 21, 1);
  expect(list.current!.selectionScope.key).toBe(clearedKey);
  expect(queryFn.mock.calls.map(([params]) => params.filters)).toEqual([
    JSON.stringify(filters),
    undefined,
    undefined,
  ]);
  expect(initialize).toHaveBeenCalledOnce();
});

it('删除第 21 条后自动回到首页，刷新使用新页码，数据增加后仍能再次翻页', async () => {
  const { queryFn, updateTotal } = await renderList(21);
  await act(async () => list.current!.onPageChange(2, 20));
  await expectPage(2, 21, 1);
  await act(() => updateTotal(20));
  await expectPage(1, 20, 20);
  await act(async () => list.current!.onRefresh());
  expect(queryFn.mock.calls.map(([params]) => params.pageNum)).toEqual([1, 2, 2, 1, 1]);

  await act(() => updateTotal(22));
  await expectPage(1, 22, 20);
  await act(async () => list.current!.onPageChange(2, 20));
  await expectPage(2, 22, 2);
  await act(() => updateTotal(21));
  await expectPage(2, 21, 1);
});

it('重访缓存尾页时首次选中的旧行，在真实响应总数缩减后不会留在命令或导出中', async () => {
  const { queryFn, updateTotal } = await renderList(21);
  await expectPage(1, 21, 20);
  await act(async () => list.current!.onPageChange(2, 20));
  await expectPage(2, 21, 1);
  await act(async () => list.current!.onPageChange(1, 20));
  await expectPage(1, 21, 20);
  // 其他用户在当前页显示 21 条期间删除尾行，本页尚未重新请求。
  await updateTotal(20, false);
  let finish!: () => void;
  queryFn.mockImplementationOnce(
    () =>
      new Promise((resolve) => {
        finish = () => resolve({ pageNum: 2, pageSize: 20, total: 20, records: [] });
      }),
  );
  await act(async () => list.current!.onPageChange(2, 20));
  expect(list.current!.query.isFetching).toBe(true);
  expect(list.current!.query.isLoading).toBe(false);
  expect(list.current!.records).toEqual([21]);
  await act(async () => selection.current!.setSelectedRowKeys(['21']));
  expect(selection.current!.selectedIds).toEqual(['21']);
  await act(async () => {
    finish();
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  await expectPage(1, 20, 20);
  expect(selection.current!.selectedIds).toEqual([]);
});

it('旧分页响应晚到不能改写新关键词下的页码、总数和已选记录', async () => {
  const { queryFn } = await renderList(21);
  await expectPage(1, 21, 20);
  let finish!: () => void;
  queryFn.mockImplementationOnce(
    () =>
      new Promise((resolve) => {
        finish = () => resolve({ pageNum: 2, pageSize: 20, total: 0, records: [] });
      }),
  );
  await act(async () => list.current!.onPageChange(2, 20));
  await act(async () => list.current!.onSearch('采购'));
  await expectPage(1, 21, 20);
  await act(async () => list.current!.onPageChange(2, 20));
  await expectPage(2, 21, 1);
  await act(async () => selection.current!.setSelectedRowKeys(['21']));
  await act(async () => finish());
  await expectPage(2, 21, 1);
  expect(selection.current!.selectedIds).toEqual(['21']);
});

it('已有跨页选择时被拒绝，重试断网保持阻断，成功后仍不恢复旧选择', async () => {
  const { queryFn } = await renderList(21);
  await expectPage(1, 21, 20);
  await act(async () => selection.current!.setSelectedRowKeys(['1']));
  await act(async () => list.current!.onPageChange(2, 20));
  await expectPage(2, 21, 1);
  await act(async () => selection.current!.setSelectedRowKeys(['1', '21']));
  const denied = new ApiError({ source: 'API', apiCode: 100403, message: '无权访问' });
  queryFn
    .mockRejectedValueOnce(denied)
    .mockRejectedValueOnce(new ApiError({ source: 'NETWORK', message: '断网' }));
  for (let attempt = 0; attempt < 2; attempt++) {
    await act(async () => {
      await list.current!.query.refetch();
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
    expect(list.current!.selectionScope.blocked).toBe(true);
    expect(selection.current!.selectedIds).toEqual([]);
  }
  await act(async () => list.current!.onRefresh());
  await expectPage(2, 21, 1);
  expect(list.current!.selectionScope.blocked).toBe(false);
  expect(selection.current!.selectedIds).toEqual([]);
});

it('总数跨页缩减时直接查询最后有效页，保留查询条件，清空后停留在首页', async () => {
  const { queryFn, updateTotal } = await renderList(42);
  await act(async () => {
    list.current!.onSearch('采购');
    list.current!.onColumnFiltersChange([
      { field: 'enabled', type: 'boolean', operator: 'IN', values: [true] },
    ]);
    list.current!.onColumnSortChange({ field: 'number', order: 'DESC' });
    list.current!.onPageChange(5, 10);
  });
  await expectPage(5, 42, 2);
  const previousParams = queryFn.mock.calls.at(-1)![0];
  await act(() => updateTotal(13));
  await expectPage(2, 13, 3);
  expect(queryFn.mock.calls.map(([params]) => params.pageNum)).toEqual([1, 5, 5, 2]);
  expect(queryFn).toHaveBeenLastCalledWith({ ...previousParams, pageNum: 2 });
  await act(() => updateTotal(0));
  await expectPage(1, 0, 0);
});
