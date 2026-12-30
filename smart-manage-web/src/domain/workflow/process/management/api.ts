import request from '@/api/request';
import type { PageForm, PageData, Result } from '@/types/api';
import type { Binding, BindingChange, BindingDetail, BindingForm } from './types';

const base = '/workflow/process/management';
const post = <T>(operation: string, data: unknown) =>
  request.post<Result<T>>(base + '/' + operation, data).then((response) => response.data.data);
export const managementApi = {
  listPage: (params: PageForm & { keyword?: string; definitionId?: string }) =>
    post<PageData<Binding>>('listPage', params),
  detail: (id: string) => post<BindingDetail>('detail', { id }),
  history: (params: PageForm & { bindingId: string }) =>
    post<PageData<BindingChange>>('history', params),
  save: (form: BindingForm & { id?: string; version?: number }) =>
    post<BindingDetail>('save', form),
  enable: (form: Pick<Binding, 'id' | 'version' | 'enabled'>) => post<void>('enable', form),
  simulate: (form: { businessType: string; orgId: string; variables: Record<string, string> }) =>
    post<{ matched: boolean; reason: string; binding?: Binding }>('simulate', form),
};
