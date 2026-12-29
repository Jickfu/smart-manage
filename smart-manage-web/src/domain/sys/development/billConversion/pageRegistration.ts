import { lazy } from 'react';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { definePageRegistrations } from '@/domain/common/registry/componentRegistry';

export default definePageRegistrations([
  {
    componentKey: componentKeys.billConversion,
    featureKey: 'sys/development/bill-conversion',
    title: '单据转换',
    pageType: 'LIST',
    menuEntry: true,
    component: lazy(() => import('./BillConversionListPage')),
  },
  {
    componentKey: componentKeys.billConversionEdit,
    featureKey: 'sys/development/bill-conversion',
    title: '单据转换',
    pageType: 'EDIT',
    component: lazy(() => import('./BillConversionEditPage')),
  },
]);
