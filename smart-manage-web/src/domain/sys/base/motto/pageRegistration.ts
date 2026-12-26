import { lazy } from 'react';
import { definePageRegistrations } from '@/domain/common/registry/componentRegistry';
import { componentKeys } from '@/domain/common/registry/componentKeys';

export default definePageRegistrations([
  {
    componentKey: componentKeys.motto,
    featureKey: 'sys/base/motto',
    title: '箴言管理',
    pageType: 'LIST',
    component: lazy(() => import('./MottoListPage')),
  },
]);
