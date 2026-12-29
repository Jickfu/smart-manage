import type { BillVersion } from './types';

/** 业务键和发布版本同时隔离，字段变更后不把旧版投影当成新版详情。 */
export const billQueryKeys = {
  all: ['sys', 'bill'] as const,
  definition: (objectKey: string) => [...billQueryKeys.all, 'definition', objectKey] as const,
  records: () => [...billQueryKeys.all, 'records'] as const,
  lists: (objectKey: string) => [...billQueryKeys.records(), objectKey, 'list'] as const,
  list: ({ objectKey, publishedVersion }: BillVersion) =>
    [...billQueryKeys.lists(objectKey), publishedVersion] as const,
  details: (objectKey: string) => [...billQueryKeys.records(), objectKey, 'detail'] as const,
  record: (objectKey: string, id?: string) => [...billQueryKeys.details(objectKey), id] as const,
  detail: ({ objectKey, publishedVersion }: BillVersion, id?: string) =>
    [...billQueryKeys.record(objectKey, id), publishedVersion] as const,
};
