import request from '@/api/request';
import type { PageData, Result } from '@/types/api';
import type {
  FeatureCatalogRow,
  FeatureDataObject,
  FeatureListForm,
  FeatureSaveForm,
  FeatureVO,
} from './types';

export const featureApi = {
  catalog: () =>
    request
      .get<Result<FeatureCatalogRow[]>>('/sys/base/feature/catalog')
      .then((response) => response.data.data),
  listPage: (form: FeatureListForm) =>
    request
      .post<Result<PageData<FeatureVO>>>('/sys/base/feature/listPage', form)
      .then((response) => response.data.data),
  listAllVisible: () =>
    request
      .post<Result<FeatureVO[]>>('/sys/base/feature/listAllVisible', {})
      .then((response) => response.data.data),
  detail: (id: string) =>
    request
      .post<Result<FeatureVO>>('/sys/base/feature/detail', { id })
      .then((response) => response.data.data),
  dataObjects: (id: string) =>
    request
      .post<Result<FeatureDataObject[]>>('/sys/base/feature/data-object/list', { id })
      .then((response) => response.data.data),
  save: (form: FeatureSaveForm) =>
    request
      .post<Result<string>>('/sys/base/feature/save', form)
      .then((response) => response.data.data),
};
