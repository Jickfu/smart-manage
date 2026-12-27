import { useState } from 'react';
import type { QueryKey } from '@tanstack/react-query';
import type { PageData } from '@/types/api';
import { DATE_TIME_FORMAT, parseBeijingTime } from '@/domain/common/component/beijingTime';
import type { PageComponentProps } from '@/domain/common/page/types';
import type { ListFilterCondition } from '@/domain/common/page/list/listQuery';
import {
  useListPageQuery,
  type ListPageQueryParams,
} from '@/domain/common/page/list/useListPageQuery';
import { initialLogTimeRange } from '../../logTime';
import type { AuditLogTimeParams, AuditLogTimeRange } from './types';

interface Options<T> {
  queryKey: (time: AuditLogTimeParams) => QueryKey;
  queryFn: (params: ListPageQueryParams & AuditLogTimeParams) => Promise<PageData<T>>;
  startField: 'beginTime' | 'startTime';
  context?: PageComponentProps['context'];
}

function traceCondition(value: string): ListFilterCondition {
  return { field: 'traceId', type: 'string', operator: 'EQ', value };
}

export function useAuditLogListQuery<T>({ queryKey, queryFn, startField, context }: Options<T>) {
  const traceId = context?.traceId?.trim();
  const [timeRange, setTimeRange] = useState<AuditLogTimeRange>(() => {
    // 从历史在线日志定位时，默认近 30 天不能排除来源事件。保留可清除的时间范围。
    if (traceId && context?.createTime) {
      const date = parseBeijingTime(context.createTime);
      if (date.isValid()) return [date.startOf('day'), date.endOf('day')];
    }
    return initialLogTimeRange();
  });
  const time = {
    [startField]: timeRange?.[0].format(DATE_TIME_FORMAT),
    endTime: timeRange?.[1].format(DATE_TIME_FORMAT),
  };
  const list = useListPageQuery({
    queryKey: queryKey(time),
    queryFn: (params) => queryFn({ ...params, ...time }),
    initialColumnFilters: () => (traceId ? [traceCondition(traceId)] : []),
  });

  // 表头按自然日筛选，展开区精确到秒。同一时间列只应用最后一次设置的条件。
  const onColumnFiltersChange = (filters: ListFilterCondition[]) => {
    if (filters.some((filter) => filter.field === 'createTime')) setTimeRange(null);
    list.onColumnFiltersChange(filters);
  };
  const onTimeChange = (range: AuditLogTimeRange) => {
    setTimeRange(range);
    list.onColumnFiltersChange(
      list.columnFilters.filter((filter) => filter.field !== 'createTime'),
    );
  };

  return {
    ...list,
    locateTrace: (value: string) =>
      list.onColumnFiltersChange([
        ...list.columnFilters.filter((filter) => filter.field !== 'traceId'),
        traceCondition(value),
      ]),
    columnQueryProps: { ...list.columnQueryProps, onColumnFiltersChange },
    timeFilterProps: { value: timeRange, onChange: onTimeChange },
  };
}
