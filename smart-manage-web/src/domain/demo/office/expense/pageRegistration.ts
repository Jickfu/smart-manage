import { lazy } from 'react';
import { definePageRegistrations } from '@/domain/common/registry/componentRegistry';
import { componentKeys } from '../../componentKeys';
export default definePageRegistrations([
  {
    componentKey: componentKeys.expense,
    featureKey: 'demo/office/expense',
    title: '差旅报销单',
    pageType: 'LIST',
    component: lazy(() => import('./ExpenseListPage')),
  },
  {
    componentKey: componentKeys.expenseEdit,
    featureKey: 'demo/office/expense',
    title: '差旅报销单',
    pageType: 'EDIT',
    component: lazy(() => import('./ExpenseEditPage')),
  },
]);
