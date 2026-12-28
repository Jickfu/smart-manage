import type { Business, BusinessService } from '../types';

export const leave: Business = {
  key: 'demo.office.leave',
  name: '请假申请',
  domainId: '1',
  domainName: '示例领域',
  domainSeq: 10,
  appId: '11',
  appName: '办公管理',
  appSeq: 10,
  featureId: '101',
  featureKey: 'demo/office/leave',
  featureName: '请假申请',
  featureSeq: 10,
  conditionFields: {},
};

export const travel: Business = {
  ...leave,
  key: 'travel',
  name: '出差申请',
  featureId: '102',
  featureKey: 'demo/office/travel',
  featureName: '出差申请',
  featureSeq: 20,
};

export const expenseService: BusinessService = {
  ...travel,
  key: travel.key + ':createExpense',
  owner: travel.key,
  ownerName: travel.name,
  name: '生成差旅报销草稿',
  code: 'createExpense',
  privateToDocument: true,
  writes: true,
  inputs: [{ key: 'travelId', type: 'TEXT', name: '出差申请 ID', required: true }],
  output: { key: 'expenseId', type: 'TEXT', name: '报销单 ID', required: true },
};

export const intervalService: BusinessService = {
  ...travel,
  key: travel.key + ':daysBetween',
  owner: travel.key,
  ownerName: travel.name,
  name: '计算日期间隔',
  code: 'daysBetween',
  privateToDocument: false,
  writes: false,
  inputs: [
    { key: 'startDate', type: 'TEXT', name: '开始日期', required: true },
    { key: 'endDate', type: 'TEXT', name: '结束日期', required: true },
  ],
  output: { key: 'days', type: 'NUMBER', name: '相差天数', required: true },
};
