import type { PageForm } from '@/types/api';
import type { SchedulerScope } from '../common/schedulerScope';

export const executionStatusLabels = {
  RUNNING: '运行中',
  SUCCESS: '成功',
  FAILED: '失败',
  SKIPPED: '已跳过',
  UNKNOWN: '结果未知',
};
export type ExecutionStatus = keyof typeof executionStatusLabels;

export const executionStatusOptions = Object.entries(executionStatusLabels).map(
  ([value, label]) => ({ value, label }),
);

export interface ExecutionListForm extends PageForm, SchedulerScope {
  keyword?: string;
  status?: ExecutionStatus;
  jobId?: string;
}

export interface ExecutionVO {
  id: string;
  jobId?: string;
  jobName?: string;
  domainId: string;
  domainName: string;
  appId: string;
  appName: string;
  startTime?: string;
  endTime?: string;
  durationMs?: number | null;
  status: ExecutionStatus;
  errorMessage?: string;
  traceId?: string;
  createTime?: string;
}

export interface ExecutionDetailVO extends ExecutionVO {
  instanceId?: string;
  fireInstanceId?: string;
}
