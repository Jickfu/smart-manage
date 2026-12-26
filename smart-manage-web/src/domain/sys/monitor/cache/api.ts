import request from '@/api/request';
import type { PageData, Result } from '@/types/api';
import type {
  CacheEntry,
  CacheEntryKey,
  CacheOverview,
  CacheRuntime,
  CacheScope,
  CacheScopeFilter,
  CacheValue,
} from './types';

export const cacheApi = {
  overview: () =>
    request
      .post<Result<CacheOverview>>('/sys/monitor/cache/overview')
      .then((response) => response.data.data),
  runtime: () =>
    request
      .post<Result<CacheRuntime>>('/sys/monitor/cache/runtime')
      .then((response) => response.data.data),
  scopeTree: () =>
    request
      .post<Result<CacheScope[]>>('/sys/monitor/cache/scopeTree')
      .then((response) => response.data.data),
  clear: (cacheName: string) =>
    request
      .post<Result<string>>('/sys/monitor/cache/clear', { cacheName })
      .then((response) => response.data.data),
  clearAll: () =>
    request
      .post<Result<string>>('/sys/monitor/cache/clearAll')
      .then((response) => response.data.data),
  listPage: (
    form: {
      pageNum: number;
      pageSize: number;
      keyword?: string;
    } & CacheScopeFilter,
  ) =>
    request
      .post<Result<PageData<CacheEntry>>>('/sys/monitor/cache/listPage', form)
      .then((response) => response.data.data),
  value: (entry: CacheEntryKey, signal?: AbortSignal) =>
    request
      .post<Result<CacheValue>>('/sys/monitor/cache/value', entry, { signal })
      .then((response) => response.data.data),
  delete: (entries: CacheEntryKey[]) =>
    request
      .post<Result<string>>('/sys/monitor/cache/delete', { entries })
      .then((response) => response.data.data),
};
