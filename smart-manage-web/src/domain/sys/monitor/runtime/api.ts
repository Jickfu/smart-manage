import request from '@/api/request';
import type { Result } from '@/types/api';
import type {
  HistoryPoint,
  CurrentTelemetry,
  HostSnapshot,
  InstanceSnapshot,
  MonitorHost,
  MonitorInstance,
} from './types';

export const runtimeMonitorApi = {
  instances: () =>
    request
      .get<Result<MonitorInstance[]>>('/sys/monitor/runtime/instances')
      .then((response) => response.data.data),
  topology: () =>
    request
      .get<Result<MonitorHost[]>>('/sys/monitor/runtime/topology')
      .then((response) => response.data.data),
  hostSnapshot: (hostId: string) =>
    request
      .get<Result<CurrentTelemetry<HostSnapshot>>>('/sys/monitor/runtime/host-snapshot', {
        params: { hostId },
      })
      .then((response) => response.data.data),
  instanceSnapshot: (instanceId?: string, startupId?: string) =>
    request
      .get<
        Result<CurrentTelemetry<InstanceSnapshot>>
      >('/sys/monitor/runtime/instance-snapshot', { params: { instanceId, startupId } })
      .then((response) => response.data.data),
  retire: ({ instanceId, catalogVersion }: { instanceId: string; catalogVersion: string }) =>
    request.post<Result<void>>('/sys/monitor/runtime/instances/retire', undefined, {
      params: { instanceId, catalogVersion },
    }),
  history: (scopeType: 'HOST' | 'INSTANCE', scopeId: string, range: string) =>
    request
      .get<
        Result<HistoryPoint[]>
      >('/sys/monitor/runtime/history', { params: { scopeType, scopeId, range } })
      .then((response) => response.data.data),
};
