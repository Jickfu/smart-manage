import { lazy } from 'react';
import type { DomainExtensions } from '@/domain/common/registry/domainExtensions';
import { leaveQueryKeys } from './office/leave/queryKeys';
import { purchaseRequisitionQueryKeys } from './procurement/purchaseRequisition/queryKeys';

export default {
  billQueries: {
    'demo.procurement.purchase-requisition': (id) => [
      purchaseRequisitionQueryKeys.lists(),
      purchaseRequisitionQueryKeys.detail(id),
      purchaseRequisitionQueryKeys.summary(),
    ],
    'demo.office.leave': (id) => [leaveQueryKeys.lists(), leaveQueryKeys.detail(id)],
  },
  views: {
    'approval:demo.office.leave': lazy(() => import('./office/leave/LeaveApprovalView')),
  },
} satisfies DomainExtensions;
