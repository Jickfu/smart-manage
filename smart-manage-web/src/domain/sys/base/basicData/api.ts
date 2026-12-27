import request from '@/api/request';
import type { PageData, Result } from '@/types/api';
import type {
  BasicDataCategory,
  BasicDataCategorySaveForm,
  BasicDataDomainNode,
  BasicDataItemCategory,
  BasicDataItemDetailVO,
  BasicDataListForm,
  BasicDataListVO,
  BasicDataOption,
  BasicDataSaveForm,
  BasicDataTarget,
} from './types';
import type { NumberRuleOption } from '@/domain/sys/base/numberRule/types';

export const basicDataApi = {
  numberRuleOptions: () =>
    request
      .get<Result<NumberRuleOption[]>>('/sys/base/basic-data/numberRuleOptions')
      .then((response) => response.data.data),
  categoryTree: () =>
    request
      .get<Result<BasicDataDomainNode[]>>('/sys/base/basic-data/categoryTree')
      .then((response) => response.data.data),
  categoryDetail: (id: string) =>
    request
      .post<Result<BasicDataCategory>>('/sys/base/basic-data/categoryDetail', { id })
      .then((response) => response.data.data),
  saveCategory: (form: BasicDataCategorySaveForm) =>
    request
      .post<Result<string>>('/sys/base/basic-data/saveCategory', form)
      .then((response) => response.data.data),
  deleteCategory: (id: string, version: number) =>
    request
      .post<Result<string>>('/sys/base/basic-data/deleteCategory', { id, version })
      .then((response) => response.data.data),
  setCategoryEnabled: ({ id, version }: BasicDataTarget, enabled: boolean) =>
    request
      .post<
        Result<string>
      >(enabled ? '/sys/base/basic-data/enableCategory' : '/sys/base/basic-data/disableCategory', { id, version })
      .then((response) => response.data.data),
  createNewData: (id: string) =>
    request
      .post<Result<BasicDataItemCategory>>('/sys/base/basic-data/createNewData', { id })
      .then((response) => response.data.data),
  listPage: (form: BasicDataListForm) =>
    request
      .post<Result<PageData<BasicDataListVO>>>('/sys/base/basic-data/listPage', form)
      .then((response) => response.data.data),
  detail: (id: string) =>
    request
      .post<Result<BasicDataItemDetailVO>>('/sys/base/basic-data/detail', { id })
      .then((response) => response.data.data),
  parentOptions: (categoryId: string, excludeId?: string) =>
    request
      .get<Result<BasicDataOption[]>>('/sys/base/basic-data/parentOptions', {
        params: { categoryId, excludeId },
      })
      .then((response) => response.data.data),
  save: (form: BasicDataSaveForm) =>
    request
      .post<Result<string>>('/sys/base/basic-data/save', form)
      .then((response) => response.data.data),
  delete: (id: string, version: number) =>
    request
      .post<Result<string>>('/sys/base/basic-data/delete', { id, version })
      .then((response) => response.data.data),
  setEnabled: (items: BasicDataTarget[], enabled: boolean) =>
    request
      .post<
        Result<string>
      >(enabled ? '/sys/base/basic-data/enable' : '/sys/base/basic-data/disable', { items })
      .then((response) => response.data.data),
};
