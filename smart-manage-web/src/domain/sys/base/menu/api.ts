import request from '@/api/request';
import type { PageData, Result, MenuVO } from '@/types/api';
import type {
  MenuDetailVO,
  MenuSaveForm,
  MenuSelectVO,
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

  select: (form: {
    pageNum: number;
    pageSize: number;
    keyword?: string;
    appId: string;
    level?: number;
    excludeId?: string;
  }) =>
    request
      .post<Result<PageData<MenuSelectVO>>>('/sys/base/menu/select', form)
      .then((res) => res.data.data),

  detail: (id: string) =>
    request
      .post<Result<MenuDetailVO>>('/sys/base/menu/detail', { id })
      .then((res) => res.data.data),

  save: (form: MenuSaveForm) =>
    request.post<Result<string>>('/sys/base/menu/save', form).then((res) => res.data.data),

  delete: (id: string) =>
    request.post<Result<string>>('/sys/base/menu/delete', { id }).then((res) => res.data.data),

  setEnabled: (ids: string[], enabled: boolean) =>
    request
      .post<Result<string>>(enabled ? '/sys/base/menu/enable' : '/sys/base/menu/disable', { ids })
      .then((res) => res.data.data),
};
