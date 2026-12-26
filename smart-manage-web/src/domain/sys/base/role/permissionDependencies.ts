import { orgAccess } from '../org/permissions';
import { permissionAccess } from '../permission/permissions';
import { userAccess } from '../user/permissions';
import { roleAccess } from './permissions';
import type { RolePermissionWorkspace } from './types';

const user = userAccess.permissions;
const role = roleAccess.permissions;
const organization = orgAccess.permissions;
const permission = permissionAccess.permissions;

/** 显式记录页面工作流的依赖。允许其他角色提供入口，因此只建议联选，不改变服务端鉴权。 */
const dependencies = new Map<string, string[]>([
  [user.list, [organization.listPage]],
  [organization.save, [organization.detail]],
  [user.save, [user.detail]],
  [role.save, [role.detail]],
  [permission.save, [permission.detail]],
]);
for (const action of [
  organization.detail,
  organization.enable,
  organization.disable,
  organization.archive,
  organization.unarchive,
]) {
  dependencies.set(action, [organization.listPage]);
}
for (const action of [
  user.detail,
  user.enable,
  user.disable,
  user.delete,
  user.assignRoles,
  user.resetPassword,
  user.effectivePermissions,
]) {
  dependencies.set(action, [user.list]);
}
for (const action of [
  role.detail,
  role.delete,
  role.assignPermissions,
  role.assignDataScopes,
  role.setDefault,
  role.members,
]) {
  dependencies.set(action, [role.list]);
}
for (const action of [permission.detail, permission.delete, permission.usage]) {
  dependencies.set(action, [permission.list]);
}

export function missingPermissionDependencies(
  options: RolePermissionWorkspace['permissions'],
  selected: readonly string[],
  menuDependencies: RolePermissionWorkspace['menuDependencies'],
) {
  const selectable = options.filter((option) => !option.administratorOnly);
  const byId = new Map(selectable.map((permission) => [permission.id, permission]));
  const byNumber = new Map(selectable.map((permission) => [permission.number, permission.id]));
  const groups = new Map<string, string[]>();
  for (const { permissionId, groupPermissionId } of menuDependencies) {
    const choices = groups.get(permissionId) ?? [];
    choices.push(groupPermissionId);
    groups.set(permissionId, choices);
  }
  const included = new Set(selected);
  const missing: RolePermissionWorkspace['permissions'] = [];
  // 迭代闭包只补唯一确定的父分组，不替用户在多个可用入口中选择。
  const include = (id?: string) => {
    if (!id || included.has(id)) return;
    const item = byId.get(id);
    if (!item) return;
    included.add(id);
    missing.push(item);
  };
  for (const id of included) {
    const current = byId.get(id);
    if (!current) continue;
    for (const number of dependencies.get(current.number) ?? []) include(byNumber.get(number));
    const candidates = groups.get(id);
    if (candidates?.length === 1) include(candidates[0]);
  }
  return missing;
}
