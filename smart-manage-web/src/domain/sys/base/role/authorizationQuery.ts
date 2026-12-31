import request from '@/api/request';
import type { PageData, Result } from '@/types/api';
import type { DataScopeType } from './types';

interface RoleSource {
  id: string;
  name: string;
  number: string;
  manual: boolean;
  inherited: boolean;
  effective: boolean;
  defaultScope: DataScopeType;
}
interface ScopeRule {
  roleId: string;
  resourceType: string;
  action?: string | null;
  scopeType: DataScopeType;
  orgNames?: string | null;
}
export interface UserPermissions {
  name: string;
  administrator: boolean;
  enabled: boolean;
  orgId?: string;
  assignments: Array<{
    orgId: string;
    orgName: string;
    primaryAssignment: boolean;
    enabled: boolean;
    archived: boolean;
  }>;
  roles: RoleSource[];
  permissions: Array<{
    id: string;
    name: string;
    number: string;
    featureName?: string;
    appName: string;
    roleNames: string;
  }>;
  scopes: ScopeRule[];
  scopeResources: Array<{
    resourceType: string;
    name: string;
    enabled: boolean;
    actions: string[];
  }>;
}
export interface RoleMember {
  userId: string;
  name: string;
  username: string;
  orgId: string;
  orgName: string;
  enabled: boolean;
  orgEnabled: boolean;
  archived: boolean;
  administrator: boolean;
  manual: boolean;
  inherited: boolean;
}
interface RoleMembers {
  name: string;
  defaultRole: boolean;
  manualCount: number;
  inheritedCount: number;
  page: PageData<RoleMember>;
}
interface PermissionUsage {
  number: string;
  name: string;
  featureName?: string;
  appName: string;
  administratorOnly: boolean;
  roles: Array<{ id: string; number: string; name: string }>;
  menus: Array<{ name: string; number: string; enabled: boolean }>;
}
export type MemberSource = 'MANUAL' | 'INHERITED';
export const authorizationQuery = {
  effectivePermissions: (userId: string, orgId?: string) =>
    request
      .post<Result<UserPermissions>>('/sys/base/user/effectivePermissions', { userId, orgId })
      .then((response) => response.data.data),
  members: (form: {
    roleId: string;
    keyword: string;
    source?: MemberSource;
    pageNum: number;
    pageSize: number;
  }) =>
    request
      .post<Result<RoleMembers>>('/sys/base/role/members', form)
      .then((response) => response.data.data),
  usage: (id: string) =>
    request
      .post<Result<PermissionUsage>>('/sys/base/permission/usage', { id })
      .then((response) => response.data.data),
};

export const sourceLabel = (item: { manual: boolean; inherited: boolean }) =>
  item.inherited ? (item.manual ? '手工分配、默认继承' : '默认继承') : '手工分配';

const labels: Record<DataScopeType, string> = {
  ALL: '全部数据',
  SELF: '本人相关',
  ORG: '本组织',
  ORG_AND_CHILDREN: '本组织及下级',
  CUSTOM_ORGS: '指定组织',
};

// 仅解释服务端返回的生效角色。每个角色按操作、资源、角色默认值依次取一条，再并列展示各来源。
export function describeScopes(user: UserPermissions) {
  const roles = user.roles.filter((role) => role.effective);
  const targets = new Map<string, { resourceType: string; action?: string | null }>();
  const resources = new Map(
    user.scopeResources.map((resource) => [resource.resourceType, resource]),
  );
  // 即使没有操作例外，按角色控制的操作也要能查到实际继承来源。
  for (const { resourceType, actions } of user.scopeResources) {
    for (const action of actions) {
      targets.set(JSON.stringify([resourceType, action]), { resourceType, action });
    }
  }
  const rules = new Map<string, ScopeRule>();
  for (const rule of user.scopes) {
    targets.set(JSON.stringify([rule.resourceType, rule.action ?? null]), rule);
    rules.set(JSON.stringify([rule.roleId, rule.resourceType, rule.action ?? null]), rule);
  }
  return [{ resourceType: '', action: null }, ...targets.values()].flatMap(
    ({ resourceType, action }) =>
      roles.map((role) => {
        const rule =
          rules.get(JSON.stringify([role.id, resourceType, action ?? null])) ??
          rules.get(JSON.stringify([role.id, resourceType, null]));
        const type = rule?.scopeType ?? role.defaultScope;
        const resource = resources.get(resourceType);
        const inactive =
          !!resourceType &&
          (!resource?.enabled || (!!action && !resource.actions.includes(action)));
        return {
          key: JSON.stringify([role.id, resourceType, action]),
          resource: resourceType ? (resource?.name ?? '未登记') : '角色默认',
          resourceType,
          inactive,
          action: action ?? '默认',
          role: role.name,
          source: rule ? (rule.action ? '操作覆盖' : '资源默认') : '角色默认',
          scope: type === 'CUSTOM_ORGS' ? rule?.orgNames || '未指定组织' : labels[type],
        };
      }),
  );
}
