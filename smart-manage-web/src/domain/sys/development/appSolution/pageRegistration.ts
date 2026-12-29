import { lazy } from 'react';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { definePageRegistrations } from '@/domain/common/registry/componentRegistry';

export default definePageRegistrations([
  {
    componentKey: componentKeys.appSolution,
    featureKey: 'sys/development/app-solution',
    title: '应用方案',
    pageType: 'LIST',
    menuEntry: true,
    component: lazy(() => import('./AppSolutionListPage')),
  },
  {
    componentKey: componentKeys.appSolutionEdit,
    featureKey: 'sys/development/app-solution',
    title: '应用方案',
    pageType: 'EDIT',
    component: lazy(() => import('./AppSolutionEditPage')),
  },
]);
