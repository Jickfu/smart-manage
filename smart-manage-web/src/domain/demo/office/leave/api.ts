import request from '@/api/request';
import type { PageData, PageForm, Result } from '@/types/api';
import type { BusinessAttachment } from '@/domain/common/attachment/types';
import type { WorkflowProgress } from '../common/progress';
export interface LeaveDetail {
  id: string;
  version: number;
  number: string;
  clientKey: string;
  orgId: string;
  applicantId: string;
  orgName?: string;
  applicantName?: string;
  progress?: WorkflowProgress;
  bizDate: string;
  leaveType: string;
  startTime: string;
  endTime: string;
  days: number;
  reason: string;
  billStatus: string;
  currentInstanceId?: string;
  lastOutcome?: string;
  attachments: BusinessAttachment[];
  retainedAttachmentIds: string[];
}
export type LeaveListItem = Omit<
  LeaveDetail,
  'clientKey' | 'bizDate' | 'leaveType' | 'attachments' | 'retainedAttachmentIds'
>;
export interface LeaveWorkflowRound {
  instanceId: string;
  definitionId: string;
  state: 'RUNNING' | 'SUSPENDED' | 'APPROVED' | 'REJECTED' | 'WITHDRAWN' | 'TERMINATED';
  active: boolean;
  currentNode: string;
  createTime: string;
}
const post = <T>(path: string, data: unknown) =>
  request
    .post<Result<T>>(`/demo/office/leave/${path}`, data)
    .then((response) => response.data.data);
export const leaveApi = {
  listPage: (form: PageForm) => post<PageData<LeaveListItem>>('listPage', form),
  detail: (id: string) => post<LeaveDetail>('detail', { id }),
  approval: (id: string, instanceId: string) =>
    post<LeaveDetail>('approval-detail', { id, instanceId }),
  businessApproval: (id: string, instanceId: string) =>
    post<LeaveDetail>('business-approval-detail', { id, instanceId }),
  workflowRounds: (id: string) => post<LeaveWorkflowRound[]>('workflow-rounds', { id }),
  save: (form: Record<string, unknown>) => post<string>('save', form),
  submit: (form: Record<string, unknown>) => post<string>('submit', form),
  delete: (id: string, version: number) => post('delete', { id, version }),
};
