import { lazy } from 'react';
import type { DomainExtensions } from '@/domain/common/registry/domainExtensions';

const approval = lazy(() => import('./process/task/ApprovalView'));

export default {
  views: {
    'inbox.tasks': lazy(() => import('./process/task/TaskCenter')),
    'inbox.tasks.preview': lazy(() => import('./process/task/TaskPreview')),
    'message:workflow.process.instance:approval': approval,
    'workflow.approval': approval,
  },
} satisfies DomainExtensions;
