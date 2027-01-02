import { useContext } from 'react';
import { queryOptions, useQueries, type UseQueryResult } from '@tanstack/react-query';
import { billApi } from './api';
import { sampleReference } from './billSample';
import { isReference, referenceLabel } from './billValues';
import type { ListSource } from './listModel';
import type { BillListFilter } from './listTypes';
import { billQueryKeys } from './queryKeys';
import { ReferenceResolutionContext } from './referenceResolution';
import type { BillOption, BillVersion } from './types';

export type ListPublication = BillVersion & { orgId: string };

/** 引用选择器和筛选摘要共享查询缓存。回显个人方案时仍按当前组织和列表可见范围批量解析。 */
export function listReferenceQuery(
  published: ListPublication | undefined,
  source: ListSource,
  ids: string[],
) {
  const revision = published && {
    objectKey: published.objectKey,
    publishedVersion: published.publishedVersion,
  };
  return queryOptions({
    queryKey: [
      ...(published ? billQueryKeys.list(published) : ['bill-preview']),
      published?.orgId,
      'labels',
      source.path,
      ids,
    ],
    enabled: !!revision && ids.length > 0,
    staleTime: 60000,
    queryFn: async (): Promise<BillOption[]> => {
      if (!revision) return [];
      const page = await billApi.referenceOptions(revision, source.field.id, {
        scope: 'LIST',
        ids,
        pageNum: 1,
        pageSize: 100,
      });
      return page.records;
    },
    meta: { errorPresentation: 'local' },
  });
}

/** 筛选控件和摘要按相同的候选集合回显。设计画布只有首条示例，预览可切换多个样例。 */
export function useListReferenceValue(published?: ListPublication) {
  const examples = useContext(ReferenceResolutionContext)?.examples;
  return (
    id: string,
    source: ListSource,
    result: Pick<UseQueryResult<BillOption[]>, 'data' | 'isError'>,
  ) => {
    if (published && result.isError) return { id, name: '引用加载失败' };
    const options = published ? result.data : examples?.get(source.field.id);
    if (!published && !options && id === 'preview') return sampleReference(source.field);
    return (
      options?.find((item) => item.id === id) ?? {
        id,
        name: options || !published ? '引用已失效' : '加载中…',
      }
    );
  };
}

export function useListReferenceLabels(
  published: ListPublication | undefined,
  sources: Map<string, ListSource>,
  filters: BillListFilter[],
) {
  const keys = new Map<string, number>();
  const queries: ReturnType<typeof listReferenceQuery>[] = [];
  const index = new Map<BillListFilter, number>();
  for (const item of filters) {
    const source = sources.get(item.path);
    if (!source || source.property || !isReference(source.field) || !item.values.length) continue;
    const key = JSON.stringify([item.path, item.values]);
    if (!keys.has(key)) {
      keys.set(key, queries.length);
      queries.push(listReferenceQuery(published, source, item.values));
    }
    index.set(item, keys.get(key)!);
  }
  const results = useQueries({ queries });
  const resolve = useListReferenceValue(published);
  return (item: BillListFilter, source: ListSource) => {
    const position = index.get(item);
    if (position == null) return;
    const result = results[position]!;
    return item.values.map((value) => ({
      value,
      label: referenceLabel(source.field, resolve(value, source, result)),
    }));
  };
}
