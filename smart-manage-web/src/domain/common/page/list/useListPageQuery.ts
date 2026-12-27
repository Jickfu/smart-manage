import { useState, useCallback } from 'react';
import { hashKey, useQuery } from '@tanstack/react-query';
import { getBlockingQueryError, resourcePollInterval } from '@/api/queryErrorFeedback';
import type { QueryKey } from '@tanstack/react-query';
import type { PaginationProps } from 'antd';
import type { PageData } from '@/types/api';
import type { ListFilterCondition, ListSortCondition } from './listQuery';
import { serializeListFilters } from './listQuery';

/** 标准列表查询参数 */
export interface ListPageQueryParams {
  pageNum: number;
  pageSize: number;
  keyword?: string;
  filters?: string;
  sortField?: string;
  sortOrder?: 'ASC' | 'DESC';
}

/** 标准列表查询结果 */
export type ListPageQueryResult<T> = PageData<T>;

/** useListPageQuery 配置 */
interface UseListPageQueryOptions<T> {
  /** TanStack Query 的 queryKey 前缀，如 ['domain-list'] */
  queryKey: QueryKey;
  /** 查询函数，接收 ListPageQueryParams 返回 ListPageQueryResult */
  queryFn: (params: ListPageQueryParams) => Promise<ListPageQueryResult<T>>;
  /** 初始每页条数，默认 20 */
  initialPageSize?: number;
  /** 页面初始化时生成可见的列筛选条件，用户可修改或清空。 */
  initialColumnFilters?: () => ListFilterCondition[];
  /** 依赖范围尚未确定时暂停列表请求和手动刷新。 */
  enabled?: boolean;
  /** 活跃列表的轮询间隔（毫秒）。按当前查询条件独立暂停明确被拒的资源。 */
  refetchInterval?: number | false;
}

/**
 * 通用列表页查询 Hook — 封装分页、关键词搜索、刷新等行为。
 *
 * 约定：
 * - 查询参数变更自动触发 refetch（TanStack Query 基于 queryKey 缓存）
 * - 关键词搜索时自动重置到第 1 页
 * - 数据减少导致页码越界时，自动查询最后一个有效页
 */
export function useListPageQuery<T>({
  queryKey,
  queryFn,
  initialPageSize = 20,
  initialColumnFilters = () => [],
  enabled = true,
  refetchInterval,
}: UseListPageQueryOptions<T>) {
  const [pageNum, setPageNum] = useState(1);
  const [pageSize, setPageSize] = useState(initialPageSize);
  const [keyword, setKeyword] = useState('');
  const [columnFilters, setColumnFilters] = useState<ListFilterCondition[]>(initialColumnFilters);
  const [columnSort, setColumnSort] = useState<ListSortCondition>();
  const serializedFilters = serializeListFilters(columnFilters);
  const pageQueryKey = [...queryKey, pageNum, pageSize, keyword, serializedFilters, columnSort];

  const query = useQuery({
    // 编辑保存后只重启可能早于写入的列表首查，不打断页签晋升时刚发出的详情请求。
    meta: { errorPresentation: 'local-initial', listPage: true },
    enabled,
    refetchInterval: refetchInterval ? resourcePollInterval(refetchInterval) : false,
    queryKey: pageQueryKey,
    queryFn: () =>
      queryFn({
        pageNum,
        pageSize,
        keyword: keyword || undefined,
        filters: serializedFilters,
        sortField: columnSort?.field,
        sortOrder: columnSort?.order,
      }),
  });

  const records = query.data?.records ?? [];
  const total = query.data?.total ?? 0;

  // 翻页时可能先命中上次删除留下的空页缓存，等当前查询成功结束再纠正页码。
  if (query.isSuccess && query.fetchStatus === 'idle' && !query.isPlaceholderData) {
    const lastPage = Math.max(1, Math.ceil(total / pageSize));
    if (pageNum > lastPage) setPageNum(lastPage);
  }

  /** 关键词搜索 — 自动重置到第 1 页 */
  const onSearch = useCallback((value: string) => {
    setKeyword(value);
    setPageNum(1);
  }, []);

  /** 分页变更 */
  const onPageChange: PaginationProps['onChange'] = useCallback((nextPage, nextSize) => {
    setPageNum(nextPage);
    setPageSize(nextSize);
  }, []);

  /** 手动刷新 */
  const onRefresh = useCallback(() => {
    if (query.isEnabled) query.refetch();
  }, [query]);

  const resetPage = useCallback(() => setPageNum(1), []);

  const onColumnFiltersChange = useCallback((filters: ListFilterCondition[]) => {
    setColumnFilters(filters);
    setPageNum(1);
  }, []);

  const onColumnSortChange = useCallback((sort?: ListSortCondition) => {
    setColumnSort(sort);
    setPageNum(1);
  }, []);

  return {
    /** TanStack Query 原始结果（含 isLoading / isError / error 等） */
    query,
    /** 包含分页和筛选条件，用于异步操作结束后核对发起操作的那一页。 */
    pageQueryKey,
    records,
    total,
    // 同一查询翻页、切换每页条数继续保留选择，旧缓存回显期间不依据旧总数清空。
    selectionScope: {
      key: hashKey([...queryKey, keyword, serializedFilters, columnSort]),
      updatedAt: query.dataUpdatedAt,
      total:
        query.isSuccess && query.fetchStatus === 'idle' && !query.isPlaceholderData
          ? total
          : undefined,
      // 重访缓存页时行已可点击。首次勾选按这批展示行的总数建快照，不能影响此前跨页选择。
      cachedTotal: query.isPlaceholderData ? undefined : query.data?.total,
      blocked: Boolean(getBlockingQueryError(query)),
    },
    pageNum,
    pageSize,
    keyword,
    columnFilters,
    columnSort,
    onSearch,
    onPageChange,
    onRefresh,
    resetPage,
    onColumnFiltersChange,
    onColumnSortChange,
    columnQueryProps: {
      columnFilters,
      columnSort,
      onColumnFiltersChange,
      onColumnSortChange,
    },
  };
}
