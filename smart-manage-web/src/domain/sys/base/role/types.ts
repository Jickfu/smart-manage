import type { PageForm } from '@/types/api';
import type { PermissionSelectVO } from '../permission/types';

/** 全局默认角色配置，role 为空表示未设置。 */
export interface RoleDefaultVO {
  role: { id: string; number: string; name: string } | null;
  version: number;
}

export interface RoleDefaultSaveForm {
  roleId: string | null;
  previousRoleId: string | null;
  version: number;
}

/** 角色列表查询 */
export interface RoleListForm extends PageForm {
  keyword?: string;
}

/** 角色列表项 */
export interface RoleListVO {
  id: string;
  name: string;
  number: string;
  description: string;
}

/** 角色详情 */
export interface RoleDetailVO {
  id: string;
  name: string;
  number: string;
  description?: string;
  createTime?: string;
  updateTime?: string;
  version: number;
  permissionIds: string[];
  defaultDataScope: DataScopeType;
}

export type DataScopeType = 'ALL' | 'ORG_AND_CHILDREN' | 'ORG' | 'SELF' | 'CUSTOM_ORGS';

/** 角色保存 */
export interface RoleSaveForm {
  id?: string;
  version?: number;
  name: string;
  number: string;
  description?: string;
}

/** 角色选择器列表项 */
export interface RoleSelectVO {
  id: string;
  number: string;
  name: string;
  description?: string;
}

export interface RoleDataScopeRule {
  resourceType: string;
  action?: string;
  scopeType: DataScopeType;
  orgIds: string[];
}

export interface RoleDataScopeWorkspace {
  roleId: string;
  defaultRole: boolean;
  roleNumber: string;
  roleName: string;
  version: number;
  defaultDataScope: Exclude<DataScopeType, 'CUSTOM_ORGS'>;
  resources: Record<string, string[]>;
  resourceNames: Record<string, string>;
  inactiveResources: string[];
  rules: RoleDataScopeRule[];
}

export interface RolePermissionWorkspace {
  id: string;
  number: string;
  name: string;
  defaultRole: boolean;
  permissionIds: string[];
  permissions: PermissionSelectVO[];
  menuDependencies: { permissionId: string; groupPermissionId: string }[];
}
