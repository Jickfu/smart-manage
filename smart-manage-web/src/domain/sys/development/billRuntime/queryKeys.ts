import type { BillVersion, ReferenceTreeSource } from './types';

/** 业务键和发布版本同时隔离，字段变更后不把旧版投影当成新版详情。 */
export const billQueryKeys = {
  all: ['sys', 'bill'] as const,
  definition: (objectKey: string) => [...billQueryKeys.all, 'definition', objectKey] as const,
  records: () => [...billQueryKeys.all, 'records'] as const,
  trees: () => [...billQueryKeys.all, 'tree'] as const,
  tree: (orgId: string | undefined, revision?: BillVersion, source?: ReferenceTreeSource) =>
    [...billQueryKeys.trees(), orgId, revision, source] as const,
  lists: (objectKey: string) => [...billQueryKeys.records(), objectKey, 'list'] as const,
  list: ({ objectKey, publishedVersion }: BillVersion) =>
    [...billQueryKeys.lists(objectKey), publishedVersion] as const,
  details: (objectKey: string) => [...billQueryKeys.records(), objectKey, 'detail'] as const,
  record: (objectKey: string, id?: string) => [...billQueryKeys.details(objectKey), id] as const,
  detail: ({ objectKey, publishedVersion }: BillVersion, id?: string) =>
    [...billQueryKeys.record(objectKey, id), publishedVersion] as const,
};

/** 资料保存和启停会改变消费单据的列表、筛选摘要、详情与分组树。定义和未保存的编辑快照仍由各页签持有。 */
export function masterDataRefreshKeys() {
  return [
    billQueryKeys.records(),
    billQueryKeys.trees(),
    ['ref-selector', ['bill-reference']],
    ['bill-reference'],
  ] as const;
}
