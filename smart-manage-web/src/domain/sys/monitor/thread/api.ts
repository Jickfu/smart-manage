import request from '@/api/request';
import type { Result } from '@/types/api';
import type { ThreadCollectForm, ThreadDiagnosticResult } from './types';

export const threadDiagnosticApi = {
  list: (instanceId: string, startupId: string) =>
    request
      .get<
        Result<ThreadDiagnosticResult>
      >('/sys/monitor/thread/list', { params: { instanceId, startupId } })
      .then((response) => response.data.data),
  detail: (instanceId: string, threadId: number, startupId: string) =>
    request
      .get<Result<ThreadDiagnosticResult>>(`/sys/monitor/thread/${threadId}`, {
        params: { instanceId, startupId, maxDepth: 128 },
      })
      .then((response) => response.data.data),
  hot: (form: ThreadCollectForm) =>
    request
      .post<Result<ThreadDiagnosticResult>>('/sys/monitor/thread/hot', form)
      .then((response) => response.data.data),
  dump: (form: ThreadCollectForm) =>
    request
      .post<Result<ThreadDiagnosticResult>>('/sys/monitor/thread/dump', form)
      .then((response) => response.data.data),
  deadlocks: (form: ThreadCollectForm) =>
    request
      .post<Result<ThreadDiagnosticResult>>('/sys/monitor/thread/deadlocks', form)
      .then((response) => response.data.data),
};
