import { it, expect } from 'vitest';
import { describeScopes, sourceLabel, type UserPermissions } from './authorizationQuery';

it('同一组织的手工和默认来源保留两种标记', () => {
  expect(sourceLabel({ manual: true, inherited: true })).toBe('手工分配、默认继承');
  expect(sourceLabel({ manual: false, inherited: true })).toBe('默认继承');
});
it('按角色分别解析操作、资源和角色默认范围，排除无效角色', () => {
  const base = {
    number: 'user',
    manual: true,
    inherited: false,
    effective: true,
    defaultScope: 'SELF' as const,
  };
  const user: UserPermissions = {
    name: '用户',
    administrator: false,
    enabled: true,
    assignments: [],
    permissions: [],
    roles: [
      { ...base, id: '1', name: '采购' },
      { ...base, id: '2', name: '财务' },
      { ...base, id: '3', name: '已停用', effective: false },
    ],
    scopeResources: [
      { resourceType: 'ORDER', name: '采购单', enabled: true, actions: ['READ', 'SAVE'] },
    ],
    scopes: [
      { roleId: '1', resourceType: 'ORDER', scopeType: 'ORG' },
      {
        roleId: '1',
        resourceType: 'ORDER',
        action: 'READ',
        scopeType: 'CUSTOM_ORGS',
        orgNames: '一部、二部',
      },
      { roleId: '2', resourceType: 'ORDER', action: 'SAVE', scopeType: 'ALL' },
    ],
  };
  const rows = describeScopes(user);
  expect(rows).toHaveLength(8);
  const inherited = describeScopes({
    ...user,
    scopes: [],
    scopeResources: [
      {
        resourceType: 'demo.trip_lab.expense',
        name: '差旅报销',
        enabled: false,
        actions: ['READ'],
      },
    ],
  });
  expect(inherited.filter((row) => row.action === 'READ')).toHaveLength(2);
  expect(inherited.at(-1)).toMatchObject({
    resource: '差旅报销',
    resourceType: 'demo.trip_lab.expense',
    source: '角色默认',
    inactive: true,
  });
  expect(rows.filter((row) => row.action === 'READ').map((row) => row.scope)).toEqual([
    '一部、二部',
    '本人相关',
  ]);
  expect(rows.filter((row) => row.action === 'SAVE').map((row) => row.scope)).toEqual([
    '本组织',
    '全部数据',
  ]);
});
