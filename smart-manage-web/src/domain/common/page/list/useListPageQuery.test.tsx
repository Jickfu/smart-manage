// @vitest-environment jsdom
import { act, createRef, useImperativeHandle } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, expect, it, vi } from 'vitest';
import type { ListFilterCondition } from './listQuery';
import { useListPageQuery, type ListPageQueryParams } from './useListPageQuery';

const queryKey = ['test-list'];
const list = createRef<ReturnType<typeof useListPageQuery<number>>>();
const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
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
    useImperativeHandle(list, () => result);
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
    updateTotal: (nextTotal: number) => {
      total = nextTotal;
      return client.invalidateQueries({ queryKey });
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
