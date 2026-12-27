import { lazy } from 'react';
import type { ApplicationHomeRegistration } from '@/domain/common/registry/applicationHomeRegistry';

export default [
  { appNumber: 'process', component: lazy(() => import('./process/home/ProcessHome')) },
] satisfies readonly ApplicationHomeRegistration[];
