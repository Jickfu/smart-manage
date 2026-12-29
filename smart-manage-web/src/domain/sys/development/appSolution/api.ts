import request from '@/api/request';
import type { PageData, Result } from '@/types/api';
import type {
  Catalog,
  Detail,
  Install,
  Installed,
  ListParams,
  Plan,
  Publish,
  Run,
  Save,
  Solution,
} from './types';

const basePath = '/sys/development/app-solution/';

function post<Response>(operation: string, params: object, signal?: AbortSignal) {
  return request
    .post<Result<Response>>(basePath + operation, params, { signal })
    .then((response) => response.data.data);
}

export const appSolutionApi = {
  listPage: (params: ListParams) => post<PageData<Solution>>('listPage', params),
  installedPage: (params: ListParams) => post<PageData<Installed>>('installedPage', params),
  historyPage: (params: ListParams) => post<PageData<Run>>('historyPage', params),
  detail: (id: string, signal: AbortSignal) => post<Detail>('detail', { id }, signal),
  catalog: (signal: AbortSignal) => post<Catalog>('catalog', {}, signal),
  save: (params: Save) => post<Detail>('save', params),
  publish: (params: Publish) => post<Detail>('publish', params),
  download: (params: { id: string; release: string }) =>
    request
      .post<Blob>(basePath + 'download', params, { responseType: 'blob' })
      .then((response) => response.data),
  plan: (content: string) => post<Plan>('plan', { content }),
  install: (params: Install) => post<Run>('install', params),
};
