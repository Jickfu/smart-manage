import { lazy } from 'react';
import { definePageRegistrations } from '@/domain/common/registry/componentRegistry';

export default definePageRegistrations([
  {
    featureKey: 'sys/development/bill-object',
    componentKey: 'sys/development/bill-object',
    title: '业务对象目录',
    pageType: 'LIST',
    menuEntry: true,
    component: lazy(() => import('./BillObjectListPage')),
  },
]);
