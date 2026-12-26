import request from '@/api/request';
import type { SchedulerCatalogNode } from '../common/schedulerScope';
import type { PageData, Result } from '@/types/api';
import type { ExecutionDetailVO, ExecutionListForm, ExecutionVO } from './types';

export const executionApi = {
  catalog: () =>
    request
      .post<Result<SchedulerCatalogNode[]>>('/sys/scheduler/execution/catalog')
      .then((response) => response.data.data),
  listPage: (form: ExecutionListForm) =>
    request
      .post<Result<PageData<ExecutionVO>>>('/sys/scheduler/execution/listPage', form)
      .then((response) => response.data.data),
  detail: (id: string, startTime: string) =>
    request
      .post<Result<ExecutionDetailVO>>('/sys/scheduler/execution/detail', { id, startTime })
      .then((response) => response.data.data),
};
