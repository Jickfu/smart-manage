import { useState } from 'react';
import { type QueryKey, skipToken, useQuery, useQueryClient } from '@tanstack/react-query';
import { ApiError } from '@/api/ApiError';
import { getBlockingQueryError, resourcePollInterval } from '@/api/queryErrorFeedback';
import type { PageComponentProps } from '@/domain/common/page/types';
import { runtimeMonitorApi } from './api';
import { runtimeMonitorQueryKeys } from './queryKeys';
import type { MonitorInstance } from './types';

// 每次显式定位由页面按 revision 重挂载，首次目录成功后仅应用一次目标。
// 实例已重启或主机不匹配时不能退回当前节点，以免将操作转给另一进程。
function initialInstance(instances: MonitorInstance[], context: PageComponentProps['context']) {
  if (context?.instanceId) {
    return instances.find(
      (item) =>
        item.instanceId === context.instanceId &&
        (!context.startupId || item.startupId === context.startupId) &&
        (!context.hostId || item.hostId === context.hostId),
    );
  }
  if (context?.hostId) {
    const candidates = instances.filter(
      (item) => item.hostId === context.hostId && item.lifecycle === 'ACTIVE',
    );
    return candidates.find((item) => item.online) ?? candidates[0];
  }
  return instances.find((item) => item.current) ?? instances[0];
}

/** 目录中的 current 是响应这次请求的节点，只能用于首次选择。各工作台页签独立保留目标。 */
export function useMonitorInstances(
  active: boolean,
  scope: 'online' | 'catalog',
  context?: PageComponentProps['context'],
) {
  const queryClient = useQueryClient();
  const [selectedId, selectInstance] = useState<string | null>();
  const query = useQuery({
    // 首次定位不使用旧目录，读取失败由页面提供重试，不能按有缓存的后台刷新再弹一次提示。
    meta: {
      errorPresentation: selectedId === undefined ? 'local' : 'local-initial',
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
  // 进程冲突与快照共用查询缓存。慢 SQL 和线程诊断切换或重开页签后仍需撤下旧进程，历史查询不受影响。
  const target = scope === 'online' ? selected : undefined;
  const conflictKey = runtimeMonitorQueryKeys.startupConflict(
    target?.instanceId,
    target?.startupId,
  );
  const { data: conflict } = useQuery<ApiError>({ queryKey: conflictKey, queryFn: skipToken });
  if (
    active &&
    selectedId === undefined &&
    directory &&
    (instances.length || context?.hostId || context?.instanceId)
  ) {
    selectInstance(initialInstance(instances, context)?.instanceId ?? null);
  } else if (selectedId && directory && !selected) {
    // 目标消失后只允许手动重选，不能把已有操作或采集参数自动转移到另一节点。
    selectInstance(null);
  }
  // 慢 SQL 和线程诊断的进程冲突使旧快照立即失效。只重读目录，新进程视图自行查询，不能重放命令。
  function handleTargetError(error: unknown, queryKey?: QueryKey): never {
    if (target?.startupId && error instanceof ApiError && error.apiCode === 100409) {
      // 旧进程的查询已无意义，取消其重试和常驻错误反馈，命令仍按原失败反馈。
      if (queryKey) void queryClient.cancelQueries({ queryKey, exact: true });
      queryClient.setQueryData(conflictKey, error);
      // 其他页签可能正等待同一轮目录刷新以确认清空目标，不能取消它。
      void queryClient.invalidateQueries(
        { queryKey: runtimeMonitorQueryKeys.instances() },
        { cancelRefetch: false },
      );
    }
    throw error;
  }
  return {
    query,
    loading: (initializing || Boolean(conflict)) && query.isFetching,
    error: getBlockingQueryError({ data: directory, error: query.error }),
    // 旧进程不可用时保留实例选择器，只有数据区需要提示重新读取目录。
    targetError: query.isFetching ? null : conflict,
    instances,
    selected,
    startupId: conflict ? undefined : target?.startupId,
    selectInstance,
    handleTargetError,
  };
}
