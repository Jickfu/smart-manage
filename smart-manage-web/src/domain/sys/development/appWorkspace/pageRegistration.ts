import { lazy } from 'react';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { definePageRegistrations } from '@/domain/common/registry/componentRegistry';

export default definePageRegistrations([
  {
    componentKey: componentKeys.appWorkspace,
    featureKey: 'sys/development/app-workspace',
    title: '应用开发',
    pageType: 'LIST',
    menuEntry: true,
    component: lazy(() => import('./AppWorkspacePage')),
  },
  {
    componentKey: componentKeys.appReleasePlan,
    featureKey: 'sys/development/app-workspace',
    title: '发布计划',
    pageType: 'EDIT',
    component: lazy(() => import('./release/ReleasePlanPage')),
  },
]);
