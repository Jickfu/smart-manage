import request from '@/api/request';
import type { PageData, Result } from '@/types/api';
import type {
  PermissionListForm,
  PermissionListVO,
  PermissionOwnerForm,
  PermissionOwnerVO,
  PermissionDetailVO,
  PermissionSaveForm,
  PermissionSelectVO,
  PermissionSelectForm,
} from './types';

export const permissionApi = {
  catalog: () =>
    request
      .get<Result<PermissionOwnerVO[]>>('/sys/base/permission/catalog')
      .then((res) => res.data.data),

  selectOwners: (form: PermissionOwnerForm) =>
    request
      .post<Result<PageData<PermissionOwnerVO>>>('/sys/base/permission/selectOwners', form)
      .then((res) => res.data.data),

  listPage: (form: PermissionListForm) =>
    request
      .post<Result<PageData<PermissionListVO>>>('/sys/base/permission/listPage', form)
      .then((res) => res.data.data),

  /** 基础资料选择器。 */
  select: (form: PermissionSelectForm) =>
    request
      .post<Result<PageData<PermissionSelectVO>>>('/sys/base/permission/select', form)
      .then((res) => res.data.data),

  detail: (id: string) =>
    request
      .post<Result<PermissionDetailVO>>('/sys/base/permission/detail', { id })
      .then((res) => res.data.data),

  save: (form: PermissionSaveForm) =>
    request.post<Result<string>>('/sys/base/permission/save', form).then((res) => res.data.data),

  delete: (id: string) =>
    request
      .post<Result<string>>('/sys/base/permission/delete', { id })
      .then((res) => res.data.data),
};
