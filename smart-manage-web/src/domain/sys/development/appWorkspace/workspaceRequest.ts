import request from '@/api/request';
import type { Result } from '@/types/api';

export const basePath = '/sys/development/app-workspace/';

export function post<Response>(operation: string, params: object, signal?: AbortSignal) {
  return request
    .post<Result<Response>>(basePath + operation, params, { signal })
    .then((response) => response.data.data);
}
