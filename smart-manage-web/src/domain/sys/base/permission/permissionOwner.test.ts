import { expect, it } from 'vitest';
import {
  buildPermissionCatalog,
  ownerIds,
  permissionOwner,
  permissionScopeParams,
  toOwnerOption,
} from './permissionOwner';
import type { PermissionOwnerVO } from './types';

const app: PermissionOwnerVO = {
  domainId: '2',
  domainName: '测试领域',
  appId: '11',
  appName: '测试应用',
  appNumber: 'test-app',
};
const feature = {
  ...app,
  featureId: '11',
  featureKey: 'test/app/feature',
  featureName: '测试功能',
};

it('应用与功能 ID 相同时选择行键仍然独立，提交只保留一种归属', () => {
  const appRow = toOwnerOption(app);
  const featureRow = toOwnerOption(feature);
  expect(appRow.key).not.toEqual(featureRow.key);
  expect(ownerIds(appRow)).toEqual({ appId: '11' });
  expect(ownerIds(featureRow)).toEqual({ featureId: '11' });
});

it('目录中的应用级节点与应用汇总节点使用不同的筛选条件', () => {
  const catalog = buildPermissionCatalog([app, feature], true);
  const group = catalog[0]!.children[0]!.children![0]!;
  expect(permissionScopeParams(group.key)).toEqual({ appId: '11' });
  expect(permissionScopeParams(group.children![0]!.key)).toEqual({ appId: '11', appLevel: true });
  expect(permissionScopeParams(group.children![1]!.key)).toEqual({ featureId: '11' });
  const selector = buildPermissionCatalog([app, feature], false);
  expect(selector[0]!.children[0]!.children![0]!.children).toEqual([]);
});

it('应用级详情无功能时可原样回显并保存，功能级详情不提交由功能推导的应用', () => {
  const detail = {
    id: '22',
    source: 'SYSTEM' as const,
    referenced: false,
    name: '访问',
    number: 'test:access',
    version: 1,
    app: { id: app.appId, name: app.appName, number: app.appNumber },
  };
  const direct = permissionOwner(detail);
  expect(direct.label).toBe('测试应用 / 应用级权限');
  expect(ownerIds(direct)).toEqual({ appId: '11' });
  const indirect = permissionOwner({
    ...detail,
    feature: { id: feature.featureId, name: feature.featureName, number: feature.featureKey },
  });
  expect(indirect.label).toBe('测试应用 / 测试功能');
  expect(ownerIds(indirect)).toEqual({ featureId: '11' });
});
