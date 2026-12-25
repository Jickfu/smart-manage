import request from '@/api/request';
import type { ListPageQueryParams } from '@/domain/common/page/list/useListPageQuery';
import type { PageData, Result } from '@/types/api';
import type {
  Administration,
  CompleteIntent,
  FlowInstance,
  FlowLog,
  FlowNotice,
  FlowTask,
  InstanceDetail,
  TaskTab,
  VersionedIntent,
} from './types';

const query = <Response>(action: string, data: object) =>
  request
    .post<Result<Response>>(`/workflow/process/${action}`, data)
    .then((response) => response.data.data);

export const runtimeApi = {
  instances: (scope: 'instance' | 'history', form: ListPageQueryParams) =>
    query<PageData<FlowInstance>>(`${scope}/listPage`, form),
  logs: (form: ListPageQueryParams) => query<PageData<FlowLog>>('log/listPage', form),
  monitor: (form: ListPageQueryParams) => query<PageData<FlowTask>>('task-monitor/listPage', form),
  notices: (form: ListPageQueryParams) => query<PageData<FlowNotice>>('notice/listPage', form),
  mine: (tab: TaskTab, form: ListPageQueryParams) =>
    query<PageData<FlowTask>>('task/listPage', { ...form, tab }),
  detail: (id: string) => query<InstanceDetail>('instance/detail', { id }),
  personalDetail: (id: string) => query<InstanceDetail>('task/detail', { id }),
  complete: (form: CompleteIntent) => query<void>('task/complete', form),
  withdraw: (form: VersionedIntent) => query<void>('task/withdraw', form),
  manage: (action: Administration, form: { id: string; version: number; reason: string }) =>
    query<void>(`instance/${action}`, form),
  reassign: (form: { id: string; version: number; userId: string; reason: string }) =>
    query<void>('task-monitor/reassign', form),
  retryNotice: (form: { id: string; version: number; reason: string }) =>
    query<void>('notice/retry', form),
};

const root = ['workflow', 'runtime'] as const;
export const runtimeKeys = {
  all: root,
  instances: (scope: 'instance' | 'history') => [...root, scope],
  logs: [...root, 'log'],
  monitor: [...root, 'task-monitor'],
  notices: [...root, 'notices'],
  mine: (tab: TaskTab) => [...root, 'mine', tab],
  // 管理视图与个人任务的授权范围不同，不能以实例标识共享缓存。
  detail: (id: string) => [...root, 'manager', id],
  personalDetail: (id: string) => [...root, 'personal', id],
};
