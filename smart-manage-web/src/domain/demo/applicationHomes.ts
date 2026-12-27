import { lazy } from 'react';
import type { ApplicationHomeRegistration } from '@/domain/common/registry/applicationHomeRegistry';

export default [
  { appNumber: 'office', component: lazy(() => import('./office/home/OfficeHome')) },
  { appNumber: 'procurement', component: lazy(() => import('./procurement/home/ProcurementHome')) },
] satisfies readonly ApplicationHomeRegistration[];
