import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { getBlockingQueryError, resourcePollInterval } from '@/api/queryErrorFeedback';
import { runtimeMonitorApi } from './api';
import { runtimeMonitorQueryKeys } from './queryKeys';

/** 目录中的 current 是响应这次请求的节点，只能用于首次选择。各工作台页签独立保留目标。 */
export function useMonitorInstances(active: boolean, scope: 'online' | 'catalog') {
  const query = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: runtimeMonitorQueryKeys.instances(),
    queryFn: runtimeMonitorApi.instances,
    enabled: active,
    refetchInterval: resourcePollInterval(active ? 10000 : false),
  });
  const [selectedId, selectInstance] = useState<string | null>();
  const instances = (query.data ?? []).filter(
    (item) => scope === 'catalog' || (item.online && item.lifecycle !== 'RETIRED'),
  );
  const selected = instances.find((item) => item.instanceId === selectedId);
  if (selectedId === undefined && instances.length) {
    selectInstance((instances.find((item) => item.current) ?? instances[0]!).instanceId);
  } else if (selectedId && query.data && !selected) {
    // 目标消失后只允许手动重选，不能把已有操作或采集参数自动转移到另一节点。
    selectInstance(null);
  }
  return {
    query,
    error: getBlockingQueryError(query),
    instances,
    selected,
    selectInstance,
  };
}
