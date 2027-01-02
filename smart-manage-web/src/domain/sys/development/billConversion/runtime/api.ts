import request from '@/api/request';
import type { PageData, PageForm, Result } from '@/types/api';
import type {
  BatchCommand,
  BatchResult,
  BillIdentity,
  BillRelation,
  DrawOption,
  DrawRule,
  DrawSource,
  DrawTarget,
  PushCommand,
  PushOption,
  PushResult,
  PushSource,
} from './types';

function post<Response>(operation: string, params: object, signal?: AbortSignal) {
  return request
    .post<Result<Response>>('/sys/development/bill-push/' + operation, params, { signal })
    .then((response) => response.data.data);
}

export const billPushApi = {
  drawOptions: (params: DrawTarget, signal: AbortSignal) =>
    post<DrawOption[]>('drawOptions', params, signal),
  drawSources: (params: DrawRule & Pick<PageForm, 'pageNum' | 'pageSize'> & { number?: string }) =>
    post<Pick<PageData<DrawSource>, 'total' | 'records'>>('drawSources', params),
  options: (params: PushSource, signal: AbortSignal) =>
    post<PushOption[]>('options', params, signal),
  batch: (params: BatchCommand) => post<BatchResult>('batch', params),
  reallocate: (
    params: BillIdentity & {
      version: number;
      rowId: string;
      shares: Array<{ relationId: string; quantity: string }>;
    },
  ) => post<boolean>('reallocate', params),
  execute: (params: PushCommand) => post<PushResult>('execute', params),
  relations: (params: BillIdentity, signal: AbortSignal) =>
    post<BillRelation[]>('relations', params, signal),
};
