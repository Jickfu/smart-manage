import { menuQueryKeys } from '../menu/queryKeys';
import { permissionQueryKeys } from '../permission/queryKeys';
import { roleQueryKeys } from '../role/queryKeys';
import { sysParamQueryKeys } from '../sysParam/queryKeys';
import { featureQueryKeys } from './queryKeys';

/** 功能登记和维护同样会影响权限、引用选择及角色授权回显。 */
export const featureMutationKeys = [
  featureQueryKeys.all,
  menuQueryKeys.details(),
  permissionQueryKeys.all,
  sysParamQueryKeys.all,
  roleQueryKeys.permissionWorkspaces(),
  ['authorization-query'],
  ['ref-selector', ['sys-menu-feature']],
  ['ref-selector', ['sys-param-feature']],
  ['ref-selector', ['sys-permission-owner']],
] as const;
