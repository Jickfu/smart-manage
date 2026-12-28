import { expect, it } from 'vitest';
import { serviceCatalog, businessCatalog } from './businessCatalog';
import { expenseService, intervalService, leave, travel } from './__fixtures__/business';

it('按目录顺序展示领域、应用和功能，每一层都可选，同功能多单据不丢失', () => {
  const second = { ...travel, key: 'travelX', name: '外派申请' };
  const billing = {
    ...leave,
    key: 'expense',
    appId: '12',
    appName: '财务',
    appSeq: 30,
    featureId: '103',
    featureName: '报销',
  };
  const other = {
    ...leave,
    key: 'other',
    domainId: '22',
    domainName: '采购',
    domainSeq: 20,
    appId: '31',
    featureId: '201',
  };
  const catalog = businessCatalog([other, billing, second, travel, leave]);
  const domains = catalog.treeData[0]?.children;
  expect(domains?.map((node) => node.title)).toEqual(['示例领域', '采购']);
  const apps = domains?.[0]?.children;
  expect(apps?.map((node) => node.title)).toEqual(['办公管理', '财务']);
  expect(apps?.[0]?.children?.map((node) => node.title)).toEqual(['请假申请', '出差申请']);
  expect(catalog.businessTypes('domain:1')).toEqual([leave.key, 'travel', 'travelX', 'expense']);
  expect(catalog.businessTypes('app:11')).toEqual([leave.key, 'travel', 'travelX']);
  expect(catalog.businessTypes('feature:102')).toEqual(['travel', 'travelX']);
  expect(catalog.businessTypes('all')).toBeUndefined();
  expect(catalog.businessTypes('feature:404')).toEqual([]);
  expect(businessCatalog([]).businessTypes('domain:1')).toEqual([]);
});

it('服务目录以提供方为范围，同一单据的多个服务只出现一个筛选项', () => {
  const catalog = serviceCatalog([intervalService, expenseService]);
  expect(catalog.treeData[0]?.title).toBe('全部业务服务');
  expect(catalog.businessTypes('feature:102')).toEqual([travel.key]);
  expect(catalog.businessTypes('feature:101')).toEqual([]);
  expect(catalog.businessTypes('all')).toBeUndefined();
});
