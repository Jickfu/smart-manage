import { useState } from 'react';
import { type QueryKey, useQuery, useQueryClient } from '@tanstack/react-query';
import { ApiError } from '@/api/ApiError';
import { getBlockingQueryError, resourcePollInterval } from '@/api/queryErrorFeedback';
import { runtimeMonitorApi } from './api';
import { runtimeMonitorQueryKeys } from './queryKeys';

/** 目录中的 current 是响应这次请求的节点，只能用于首次选择。各工作台页签独立保留目标。 */
export function useMonitorInstances(active: boolean, scope: 'online' | 'catalog') {
  const queryClient = useQueryClient();
  const [selectedId, selectInstance] = useState<string | null>();
  const [restart, setRestart] = useState<{ startupId: string; error: ApiError }>();
  const query = useQuery({
    // 首次定位不使用旧目录，读取失败由页面提供重试，不能按有缓存的后台刷新再弹一次提示。
    meta: {
      errorPresentation: selectedId === undefined || restart ? 'local' : 'local-initial',
    },
    queryKey: runtimeMonitorQueryKeys.instances(),
    queryFn: runtimeMonitorApi.instances,
    enabled: active,
    refetchInterval: resourcePollInterval(active ? 10000 : false),
  });
  // 目录由多个页签共享。首次定位等本次加载成功，不能先用其他页签缓存的旧 current 发起查询。
  const initializing =
    selectedId === undefined &&
    (!query.isFetchedAfterMount || query.fetchStatus !== 'idle' || !query.isSuccess);
  const directory = initializing ? undefined : query.data;
  const instances = (directory ?? []).filter(
    (item) =>
      scope === 'catalog' || (item.online && item.startupId && item.lifecycle !== 'RETIRED'),
  );
  const selected = instances.find((item) => item.instanceId === selectedId);
  const expired = restart !== undefined && restart.startupId === selected?.startupId;
  if (restart && !expired) setRestart(undefined);
  if (active && selectedId === undefined && instances.length) {
    selectInstance((instances.find((item) => item.current) ?? instances[0]!).instanceId);
  } else if (selectedId && directory && !selected) {
    // 目标消失后只允许手动重选，不能把已有操作或采集参数自动转移到另一节点。
    selectInstance(null);
  }
  // 慢 SQL 和线程诊断的进程冲突使旧快照立即失效。只重读目录，新进程视图自行查询，不能重放命令。
  function handleTargetError(error: unknown, queryKey?: QueryKey): never {
    if (selected?.startupId && error instanceof ApiError && error.apiCode === 100409) {
      // 旧进程的查询已无意义，取消其重试和常驻错误反馈，命令仍按原失败反馈。
      if (queryKey) void queryClient.cancelQueries({ queryKey, exact: true });
      setRestart({ startupId: selected.startupId, error });
      void queryClient.invalidateQueries({ queryKey: runtimeMonitorQueryKeys.instances() });
    }
    throw error;
  }
  return {
    query,
    loading: (initializing || expired) && query.isFetching,
    error: getBlockingQueryError({
      data: expired ? undefined : directory,
      error: query.error ?? (expired && !query.isFetching ? restart.error : null),
    }),
    instances,
    selected: expired ? undefined : selected,
    selectInstance,
    handleTargetError,
  };
}
