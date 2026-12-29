import request from '@/api/request';
import type { Result } from '@/types/api';
import type {
  BillIdentity,
  BillRelation,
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
  options: (params: PushSource, signal: AbortSignal) =>
    post<PushOption[]>('options', params, signal),
  execute: (params: PushCommand) => post<PushResult>('execute', params),
  relations: (params: BillIdentity, signal: AbortSignal) =>
    post<BillRelation[]>('relations', params, signal),
};
