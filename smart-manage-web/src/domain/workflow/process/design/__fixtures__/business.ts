import type { Business } from '../types';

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
