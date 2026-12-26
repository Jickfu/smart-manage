import request from '@/api/request';
import type { PageData, Result } from '@/types/api';
import type { MottoListForm, MottoPeriod, MottoSaveForm, MottoVO } from './types';

export const mottoApi = {
  current: (signal?: AbortSignal) =>
    request
      .post<Result<string | null>>('/sys/base/motto/current', undefined, { signal })
      .then((response) => response.data.data),
  listPage: (form: MottoListForm) =>
    request
      .post<Result<PageData<MottoVO>>>('/sys/base/motto/listPage', form)
      .then((response) => response.data.data),
  periodCounts: () =>
    request
      .post<Result<{ period: MottoPeriod; total: number }[]>>('/sys/base/motto/periodCounts')
      .then((response) => response.data.data),
  detail: (id: string) =>
    request
      .post<Result<MottoVO>>('/sys/base/motto/detail', { id })
      .then((response) => response.data.data),
  save: (form: MottoSaveForm) =>
    request
      .post<Result<string>>('/sys/base/motto/save', form)
      .then((response) => response.data.data),
  delete: (form: { id: string; version: number }) =>
    request
      .post<Result<string>>('/sys/base/motto/delete', form)
      .then((response) => response.data.data),
};
