import request from '@/api/request';
import type { PageData, Result } from '@/types/api';
import type {
  RoleDataScopeRule,
  RoleDataScopeWorkspace,
  RoleDetailVO,
  RoleDefaultVO,
  RoleDefaultSaveForm,
  RoleListForm,
  RoleListVO,
  RolePermissionWorkspace,
  RoleSaveForm,
  RoleSelectVO,
} from './types';

interface RoleSelectForm {
  pageNum: number;
  pageSize: number;
  keyword?: string;
  orgId?: string;
  excludedIds?: string[];
}

export const roleApi = {
  defaultRole: () =>
    request
      .get<Result<RoleDefaultVO>>('/sys/base/role/defaultRole')
      .then((response) => response.data.data),
  setDefault: (form: RoleDefaultSaveForm) =>
    request
      .post<Result<string>>('/sys/base/role/setDefault', form)
      .then((response) => response.data.data),
  listPage: (form: RoleListForm) =>
    request
      .post<Result<PageData<RoleListVO>>>('/sys/base/role/listPage', form)
      .then((response) => response.data.data),

  select: (form: RoleSelectForm) =>
    request
      .post<Result<PageData<RoleSelectVO>>>('/sys/base/role/select', form)
      .then((response) => response.data.data),

  assignmentOptions: (form: RoleSelectForm) =>
    request
      .post<Result<PageData<RoleSelectVO>>>('/sys/base/role/assignmentOptions', form)
      .then((response) => response.data.data),

  detail: (id: string) =>
    request
      .post<Result<RoleDetailVO>>('/sys/base/role/detail', { id })
      .then((response) => response.data.data),

  save: (form: RoleSaveForm) =>
    request
      .post<Result<string>>('/sys/base/role/save', form)
      .then((response) => response.data.data),

  deleteBatch: (ids: string[]) =>
    request
      .post<Result<string>>('/sys/base/role/deleteBatch', { ids })
      .then((response) => response.data.data),

  permissionWorkspace: (roleId: string) =>
    request
      .post<Result<RolePermissionWorkspace>>('/sys/base/role/permissionWorkspace', { id: roleId })
      .then((response) => response.data.data),

  assignPermissions: (form: {
    roleId: string;
    expectedDefaultRole: boolean;
    expectedPermissionIds: string[];
    permissionIds: string[];
  }) =>
    request
      .post<Result<string>>('/sys/base/role/assignPermissions', form)
      .then((response) => response.data.data),

  dataScopeWorkspace: (roleId: string) =>
    request
      .post<Result<RoleDataScopeWorkspace>>('/sys/base/role/dataScopeWorkspace', { id: roleId })
      .then((response) => response.data.data),

  assignDataScopes: (form: {
    roleId: string;
    expectedDefaultRole: boolean;
    version: number;
    defaultDataScope: string;
    rules: RoleDataScopeRule[];
  }) =>
    request
      .post<Result<number>>('/sys/base/role/assignDataScopes', form)
      .then((response) => response.data.data),
};
