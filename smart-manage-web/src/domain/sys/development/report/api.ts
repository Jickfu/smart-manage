import request from '@/api/request';
import type { Result, PageData } from '@/types/api';
import type { DetailQuery, HomeLayout, ReportQuery, ReportResult, ReportRow } from './types';

function post<Response>(operation: string, params: object, signal: AbortSignal) {
  return request
    .post<Result<Response>>('/sys/development/report/' + operation, params, { signal })
    .then((response) => response.data.data);
}

export const reportApi = {
  home: (application: string, signal: AbortSignal) =>
    post<HomeLayout>('home', { application }, signal),
  query: (query: ReportQuery, signal: AbortSignal) => post<ReportResult>('query', query, signal),
  details: (query: DetailQuery, signal: AbortSignal) =>
    post<PageData<ReportRow>>('details', query, signal),
};
