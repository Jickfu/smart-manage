import { lazy } from 'react';
import { definePageRegistrations } from '@/domain/common/registry/componentRegistry';
import { componentKeys } from '@/domain/common/registry/componentKeys';

export default definePageRegistrations([
  {
    componentKey: componentKeys.billDesign,
    featureKey: 'sys/development/bill-design',
    title: '单据设计器',
    pageType: 'CUSTOM',
    menuEntry: true,
    component: lazy(() => import('./BillDesignPage')),
  },
]);
