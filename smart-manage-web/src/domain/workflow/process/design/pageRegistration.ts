import { lazy } from 'react';
import { definePageRegistrations } from '@/domain/common/registry/componentRegistry';

export default definePageRegistrations([
  {
    componentKey: 'workflow/process/design',
    featureKey: 'workflow/process/design',
    title: '流程设计',
    pageType: 'LIST',
    component: lazy(() => import('./DesignListPage')),
  },
  {
    componentKey: 'workflow/process/design/edit',
    featureKey: 'workflow/process/design',
    title: '流程设计器',
    pageType: 'EDIT',
    component: lazy(() => import('./DesignEditPage')),
  },
]);
