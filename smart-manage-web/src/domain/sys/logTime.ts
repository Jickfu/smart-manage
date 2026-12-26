import type { Dayjs } from 'dayjs';
import { beijingNow, DATE_FORMAT } from '@/domain/common/component/beijingTime';
import type { ListFilterCondition } from '@/domain/common/page/list/listQuery';

// 以打开列表时的北京时间为基准，包含今天在内共 30 个自然日。清空后不再自动填回。
export function initialLogTimeRange(): [Dayjs, Dayjs] {
  const today = beijingNow();
  return [today.subtract(29, 'day').startOf('day'), today.endOf('day')];
}

export function initialLogDateFilters(field: 'startTime' | 'requestTime'): ListFilterCondition[] {
  return [
    {
      field,
      type: 'date',
      operator: 'BETWEEN',
      values: initialLogTimeRange().map((date) => date.format(DATE_FORMAT)),
    },
  ];
}
