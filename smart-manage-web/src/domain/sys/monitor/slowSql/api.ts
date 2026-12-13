import request from '@/api/request';
import type { Result } from '@/types/api';
import type { SlowSqlSnapshot } from './types';

export const slowSqlApi = {
  snapshot: (instanceId: string, startupId: string) =>
    request
      .get<Result<SlowSqlSnapshot>>('/sys/monitor/slow-sql/snapshot', {
        params: { instanceId, startupId },
      })
      .then((response) => response.data.data),
  updateThreshold: (instanceId: string, thresholdMs: number, startupId: string) =>
    request
      .post<Result<SlowSqlSnapshot>>('/sys/monitor/slow-sql/threshold', {
        instanceId,
        startupId,
        thresholdMs,
      })
      .then((response) => response.data.data),
  clear: (instanceId: string, startupId: string) =>
    request
      .post<Result<SlowSqlSnapshot>>('/sys/monitor/slow-sql/clear', { instanceId, startupId })
      .then((response) => response.data.data),
};
