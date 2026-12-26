import { lazy } from 'react';
import { definePageRegistrations } from '@/domain/common/registry/componentRegistry';

export default definePageRegistrations([
  {
    componentKey: 'workflow/process/management',
    featureKey: 'workflow/process/management',
    title: '流程管理',
    pageType: 'LIST',
    component: lazy(() => import('./ManagementListPage')),
  },
  {
    componentKey: 'workflow/process/management/edit',
    featureKey: 'workflow/process/management',
    title: '流程方案',
    pageType: 'EDIT',
    component: lazy(() => import('./ManagementEditPage')),
  },
]);
