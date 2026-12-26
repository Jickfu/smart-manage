import request from '@/api/request';
import type { PageForm, PageData, Result } from '@/types/api';
import type { Business, Definition, Trace } from './types';

const base = '/workflow/process/design';
type CatalogQuery = PageForm & { keyword?: string; businessTypes?: string[] };
const post = <T>(operation: string, data: unknown) =>
  request.post<Result<T>>(base + '/' + operation, data).then((response) => response.data.data);
export const designApi = {
  listPage: (params: CatalogQuery & { businessType?: string }) =>
    post<PageData<Definition>>('listPage', params),
  detail: (id: string) => post<Definition>('detail', { id }),
  save: (
    form: Pick<Definition, 'code' | 'name' | 'businessType' | 'model'> & {
      id?: string;
      version?: number;
    },
  ) => post<Definition>('save', form),
  delete: (form: Pick<Definition, 'id' | 'version'>) => post<void>('delete', form),
  publish: (form: Pick<Definition, 'id' | 'version'>) => post<Definition>('publish', form),
  versions: (id: string) => post<Definition[]>('versions', { id }),
  authorize: (form: { id: string; version: number; enabled: boolean; reason: string }) =>
    post<void>('authorize', form),
  businesses: () =>
    request.get<Result<Business[]>>(base + '/businesses').then((response) => response.data.data),
  businessPage: (params: CatalogQuery) => post<PageData<Business>>('businessPage', params),
  simulate: (form: { model: string; businessType: string; variables: Record<string, string> }) =>
    post<Trace>('simulate', form),
  tryScript: (form: {
    model: string;
    nodeId: string;
    businessType: string;
    variables: Record<string, string>;
  }) => post<{ result: string }>('tryScript', form),
};
