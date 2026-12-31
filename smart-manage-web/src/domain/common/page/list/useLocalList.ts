import { useState } from 'react';
import type { ListFilterCondition } from './listQuery';

/** 仅用于已完整加载的本地集合，页码独立于外层查询。 */
export function useLocalPagination() {
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(20);
  function paginate<Row>(rows: Row[]) {
    const pageNum = Math.min(page, Math.max(1, Math.ceil(rows.length / pageSize)));
    return {
      pageNum,
      pageSize,
      total: rows.length,
      dataSource: rows.slice((pageNum - 1) * pageSize, pageNum * pageSize),
      onPageChange: (next: number, size: number) => {
        setPage(next);
        setPageSize(size);
      },
    };
  }
  return { paginate, resetPage: () => setPage(1) };
}

/** 为 ListPage 提供本地分页、快速搜索和枚举筛选。行的业务取值和组合条件由页面决定。 */
export function useLocalList() {
  const { paginate, resetPage } = useLocalPagination();
  const [keyword, setKeyword] = useState('');
  const [filters, setFilters] = useState<ListFilterCondition[]>([]);
  const search = keyword.toLowerCase();
  const matches = (text: string) => text.toLowerCase().includes(search);
  function matchesEnum(field: string, value: string) {
    const values = filters.find((item) => item.field === field)?.values;
    return !values?.length || values.includes(value);
  }
  function listProps<Row>(rows: Row[]) {
    return {
      ...paginate(rows),
      quickSearchKeyword: keyword,
      onQuickSearch: (value: string) => {
        setKeyword(value.trim());
        resetPage();
      },
      columnFilters: filters,
      onColumnFiltersChange: (next: ListFilterCondition[]) => {
        setFilters(next);
        resetPage();
      },
    };
  }
  return { matches, matchesEnum, listProps, resetPage };
}
