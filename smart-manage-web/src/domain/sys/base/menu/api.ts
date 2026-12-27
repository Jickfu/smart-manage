import request from '@/api/request';
import type { PageData, Result, MenuVO } from '@/types/api';
import type {
  MenuDetailVO,
  MenuSaveForm,
  MenuCommandTarget,
  MenuFeatureVO,
  MenuOptionForm,
  MenuReferenceVO,
  MenuTreeVO,
  MenuTreeListForm,
  MenuCatalogNodeVO,
} from './types';

/** 根据应用 number 获取当前用户菜单树 */
export function getUserMenusByAppNumber(number: string) {
  return request
    .post<Result<MenuVO>>('/sys/base/menu/getUserMenusByAppNumber', { number })
    .then((res) => res.data.data);
}

export const menuApi = {
  catalog: () =>
    request.get<Result<MenuCatalogNodeVO[]>>('/sys/base/menu/catalog').then((res) => res.data.data),

  listTree: (form: MenuTreeListForm) =>
    request
      .post<Result<MenuTreeVO[]>>('/sys/base/menu/listTree', form)
      .then((res) => res.data.data),

  appOptions: (form: MenuOptionForm) =>
    request
      .post<Result<PageData<MenuReferenceVO>>>('/sys/base/menu/appOptions', form)
      .then((res) => res.data.data),

  featureOptions: (form: MenuOptionForm & { appId: string }) =>
    request
      .post<Result<PageData<MenuFeatureVO>>>('/sys/base/menu/featureOptions', form)
      .then((res) => res.data.data),

  permissionOptions: (
    form: MenuOptionForm & { appId: string } & ({ featureId: string } | { appLevel: true }),
  ) =>
    request
      .post<Result<PageData<MenuReferenceVO>>>('/sys/base/menu/permissionOptions', form)
      .then((res) => res.data.data),

  parentOptions: (form: MenuOptionForm & { appId: string; excludeId?: string }) =>
    request
      .post<Result<PageData<MenuReferenceVO>>>('/sys/base/menu/parentOptions', form)
      .then((res) => res.data.data),

  detail: (id: string) =>
    request
      .post<Result<MenuDetailVO>>('/sys/base/menu/detail', { id })
      .then((res) => res.data.data),

  save: (form: MenuSaveForm) =>
    request.post<Result<string>>('/sys/base/menu/save', form).then((res) => res.data.data),

  delete: (target: MenuCommandTarget) =>
    request.post<Result<string>>('/sys/base/menu/delete', target).then((res) => res.data.data),

  setEnabled: (items: MenuCommandTarget[], enabled: boolean) =>
    request
      .post<Result<string>>(enabled ? '/sys/base/menu/enable' : '/sys/base/menu/disable', { items })
      .then((res) => res.data.data),
};
