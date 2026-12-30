import { lazy } from 'react';
import type { DomainExtensions } from '@/domain/common/registry/domainExtensions';

const approval = lazy(() => import('./process/task/ApprovalView'));

export default {
  views: {
    'approval:publishedBill': lazy(
      () => import('@/domain/sys/development/billRuntime/BillApprovalView'),
    ),
    'inbox.tasks': lazy(() => import('./process/task/TaskCenter')),
    'inbox.tasks.preview': lazy(() => import('./process/task/TaskPreview')),
    'message:workflow.process.instance:approval': approval,
    'workflow.solutionReview': lazy(
      () => import('./process/management/solutionReview/SolutionReview'),
    ),
    'workflow.approval': lazy(() => import('./process/task/BillHistoryView')),
  },
  viewActions: {
    'workflow.approval': [
      { key: 'workflow', label: '查看流程图' },
      { key: 'opinions', label: '查看审批意见' },
      { key: 'rounds', label: '审批轮次', dialog: true },
    ],
  },
} satisfies DomainExtensions;
