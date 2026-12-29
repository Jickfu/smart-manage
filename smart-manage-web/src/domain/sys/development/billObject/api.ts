import request from '@/api/request';
import type { Result } from '@/types/api';
import type { BillObjectDetail, BillObjectSummary } from './types';

const path = '/sys/development/bill-object';

export const billObjectApi = {
  list: (signal: AbortSignal) =>
    request
      .post<Result<BillObjectSummary[]>>(path + '/list', {}, { signal })
      .then((response) => response.data.data),
  detail: (objectKey: string, signal: AbortSignal) =>
    request
      .post<Result<BillObjectDetail>>(path + '/detail', { objectKey }, { signal })
      .then((response) => response.data.data),
};
