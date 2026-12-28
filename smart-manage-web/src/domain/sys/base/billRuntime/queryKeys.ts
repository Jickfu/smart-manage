import type { BillVersion } from './types';

/** 业务键和发布版本同时隔离，字段变更后不把旧版投影当成新版详情。 */
export const billQueryKeys = {
  all: ['sys', 'bill'] as const,
  definition: (objectKey: string) => [...billQueryKeys.all, 'definition', objectKey] as const,
  lists: (objectKey: string) => [...billQueryKeys.all, objectKey, 'list'] as const,
  list: ({ objectKey, publishedVersion }: BillVersion) =>
    [...billQueryKeys.lists(objectKey), publishedVersion] as const,
  details: (objectKey: string) => [...billQueryKeys.all, objectKey, 'detail'] as const,
  detail: ({ objectKey, publishedVersion }: BillVersion, id?: string) =>
    [...billQueryKeys.details(objectKey), publishedVersion, id] as const,
};
