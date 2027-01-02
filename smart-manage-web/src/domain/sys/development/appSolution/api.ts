import request from '@/api/request';
import type { Candidate, CandidateRequest, InstallCandidate, Review } from './review/types';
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
  historyPage: (params: ListParams, signal?: AbortSignal) =>
    post<PageData<Run>>('historyPage', params, signal),
  detail: (id: string, signal: AbortSignal) => post<Detail>('detail', { id }, signal),
  catalog: (signal: AbortSignal) => post<Catalog>('catalog', {}, signal),
  save: (params: Save) => post<Detail>('save', params),
  publish: (params: Publish) => post<Detail>('publish', params),
  download: (params: { id: string; release: string; handover?: boolean }) =>
    request
      .post<Blob>(basePath + 'download', params, { responseType: 'blob' })
      .then((response) => response.data),
  plan: (content: string) => post<Plan>('plan', { content }),
  candidatePage: (params: ListParams) => post<PageData<Candidate>>('candidatePage', params),
  candidateDetail: (id: string, signal?: AbortSignal) =>
    post<Review>('candidateDetail', { id }, signal),
  previewCandidate: (params: CandidateRequest, signal?: AbortSignal) =>
    post<Review>('previewCandidate', params, signal),
  saveCandidate: (params: CandidateRequest) => post<Review>('saveCandidate', params),
  approveCandidate: (params: {
    id: string;
    version: number;
    reviewId: string;
    createAndActivate?: boolean;
  }) => post<Review>('approveCandidate', params),
  discardCandidate: (params: { id: string; version: number }) =>
    post<boolean>('discardCandidate', params),
  installCandidate: (params: InstallCandidate) => post<Run>('installCandidate', params),
  install: (params: Install) => post<Run>('install', params),
};
