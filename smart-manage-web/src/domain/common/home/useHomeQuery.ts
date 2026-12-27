import { useEffect } from 'react';
import { useQuery, useQueryClient, type UseQueryOptions } from '@tanstack/react-query';

/** 保活首页切走后不再接收旧统计，避免业务操作失效查询后仍复用未完成的首次请求。 */
export function useHomeQuery<TSource, TResult = TSource>(
  options: UseQueryOptions<TSource, Error, TResult>,
) {
  const client = useQueryClient();
  const query = useQuery({ ...options, meta: { errorPresentation: 'local-initial' } });
  const { queryKey } = options;
  const { isEnabled, fetchStatus } = query;
  useEffect(() => {
    // 组织树等查询可能与其他页面共用，仍有活跃订阅时保留请求。
    if (!isEnabled && fetchStatus !== 'idle') {
      void client.cancelQueries({ queryKey, exact: true, type: 'inactive' });
    }
  }, [client, queryKey, isEnabled, fetchStatus]);
  return query;
}
