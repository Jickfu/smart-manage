import { lazy } from 'react';
import { definePageRegistrations } from '@/domain/common/registry/componentRegistry';
import { componentKeys } from '../../componentKeys';
export default definePageRegistrations([
  {
    componentKey: componentKeys.travel,
    featureKey: 'demo/office/travel',
    title: '出差申请',
    pageType: 'LIST',
    component: lazy(() => import('./TravelListPage')),
  },
  {
    componentKey: componentKeys.travelEdit,
    featureKey: 'demo/office/travel',
    title: '出差申请',
    pageType: 'EDIT',
    component: lazy(() => import('./TravelEditPage')),
  },
]);
