import { lazy } from 'react';
import { definePageRegistrations } from '@/domain/common/registry/componentRegistry';

export default definePageRegistrations([
  {
    componentKey: 'sys/monitor/slow-sql',
    featureKey: 'sys/monitor/slow-sql',
    title: '慢 SQL 分析',
    pageType: 'CUSTOM',
    menuEntry: true,
    component: lazy(() => import('./SlowSqlMonitorPage')),
  },
]);
