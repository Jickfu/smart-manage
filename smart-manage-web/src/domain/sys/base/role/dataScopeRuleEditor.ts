import { generateUUID } from '@/utils';
import type { OrgOptionVO } from '../org/types';
import type { RoleDataScopeRule } from './types';

export interface DataScopeRuleDraft extends RoleDataScopeRule {
  localKey: string;
}

export interface DataScopeRuleError {
  index: number;
  field: 'resourceType' | 'action' | 'scopeType' | 'orgIds';
  message: string;
}

export function createDataScopeRuleDraft(rule: RoleDataScopeRule): DataScopeRuleDraft {
  return { ...rule, orgIds: [...rule.orgIds], localKey: generateUUID() };
}

/** 本地行身份不参与业务比较、校验或请求序列化。 */
export function projectDataScopeRules(drafts: readonly DataScopeRuleDraft[]): RoleDataScopeRule[] {
  return drafts.map(({ resourceType, action, scopeType, orgIds }) => ({
    resourceType,
    action,
    scopeType,
    orgIds: [...orgIds],
  }));
}

export function isRetiredRule(rule: RoleDataScopeRule, resources: Record<string, string[]>) {
  return (
    !Object.hasOwn(resources, rule.resourceType) ||
    (!!rule.action && !resources[rule.resourceType]!.includes(rule.action))
  );
}

export function validateDataScopeRules(
  rules: readonly RoleDataScopeRule[],
  resources: Record<string, string[]>,
  baseline: readonly RoleDataScopeRule[] = [],
): DataScopeRuleError[] {
  const identities = new Set<string>();
  const errors: DataScopeRuleError[] = [];
  rules.forEach((rule, index) => {
    const retained =
      isRetiredRule(rule, resources) &&
      baseline.some(
        (original) =>
          original.resourceType === rule.resourceType &&
          original.action === rule.action &&
          original.scopeType === rule.scopeType &&
          original.orgIds.length === rule.orgIds.length &&
          original.orgIds.every((org) => rule.orgIds.includes(org)),
      );
    if (!retained && !Object.hasOwn(resources, rule.resourceType)) {
      errors.push({ index, field: 'resourceType', message: '请选择有效的资源' });
    } else if (!retained && rule.action && !resources[rule.resourceType]!.includes(rule.action)) {
      errors.push({ index, field: 'action', message: '请选择该资源支持的操作' });
    }
    const identity = JSON.stringify([rule.resourceType, rule.action ?? '']);
    if (identities.has(identity)) {
      errors.push({ index, field: 'action', message: '同一资源操作只能配置一条数据范围规则' });
    }
    identities.add(identity);
    if (rule.scopeType === 'CUSTOM_ORGS' && rule.orgIds.length === 0) {
      errors.push({ index, field: 'orgIds', message: '请选择至少一个组织' });
    }
  });
  return errors;
}

export type DataScopeOrgRecord = OrgOptionVO & Record<string, unknown>;

/** 候选集缺失不代表取消授权；占位记录只用于已选值，不加入候选列表。 */
export function resolveDataScopeOrganizations(
  orgIds: readonly string[],
  organizations: readonly OrgOptionVO[],
): DataScopeOrgRecord[] {
  const organizationsById = new Map(
    organizations.map((organization) => [organization.id, organization]),
  );
  return orgIds.map((id) => ({
    ...(organizationsById.get(id) ?? {
      id,
      number: '',
      name: `未解析组织（${id}）`,
      namePath: `未解析组织（${id}）`,
    }),
  }));
}
