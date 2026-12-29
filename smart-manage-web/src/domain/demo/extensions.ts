import { lazy } from 'react';
import type { DomainExtensions } from '@/domain/common/registry/domainExtensions';
import { leaveQueryKeys } from './office/leave/queryKeys';
export default {
  billQueries: {
    'demo.office.leave': (id) => [leaveQueryKeys.lists(), leaveQueryKeys.detail(id)],
  },
  views: {
    'approval:demo.office.leave': lazy(() => import('./office/leave/LeaveApprovalView')),
  },
} satisfies DomainExtensions;
