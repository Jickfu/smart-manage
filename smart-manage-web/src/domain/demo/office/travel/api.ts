import request from '@/api/request';
import type { PageData, PageForm, Result } from '@/types/api';
import type { BusinessAttachment } from '@/domain/common/attachment/types';
import type { WorkflowProgress } from '../common/progress';

export type OfficeKind = 'travel' | 'expense';
export interface TravelRow {
  costDate: string;
  item: string;
  amount: string;
}
export interface TravelDocument {
  id: string;
  number: string;
  version: number;
  orgId: string;
  applicantId: string;
  orgName?: string;
  applicantName?: string;
  progress?: WorkflowProgress;
  clientKey?: string;
  billStatus: string;
  lastOutcome?: string;
  currentInstanceId?: string;
  sourceId?: string;
  sourceNumber?: string;
  sourceInstanceId?: string;
  bizDate: string;
  departure: string;
  destination: string;
  startDate: string;
  endDate: string;
  reason: string;
  estimatedAmount: string;
  actualAmount?: string;
  attachments?: BusinessAttachment[];
  entries: TravelRow[];
}
export type OfficeListItem = Omit<
  TravelDocument,
  'clientKey' | 'bizDate' | 'version' | 'entries' | 'attachments'
>;
export interface OfficeRound {
  instanceId: string;
  definitionId: string;
  state: string;
  currentNode?: string;
  createTime: string;
}
function post<T>(kind: OfficeKind, operation: string, data: unknown) {
  return request
    .post<Result<T>>(`/demo/office/${kind}/${operation}`, data)
    .then((result) => result.data.data);
}
export const travelApi = {
  list: (
    kind: OfficeKind,
    form: PageForm & { sourceNumber?: string; sourceId?: string; sourceInstanceId?: string },
  ) => post<PageData<OfficeListItem>>(kind, 'listPage', form),
  detail: (kind: OfficeKind, id: string) => post<TravelDocument>(kind, 'detail', { id }),
  save: (kind: OfficeKind, form: Record<string, unknown>) => post<string>(kind, 'save', form),
  submit: (form: Record<string, unknown>) => post<string>('travel', 'submit', form),
  rounds: (id: string) => post<OfficeRound[]>('travel', 'workflow-rounds', { id }),
  snapshot: (id: string, instanceId: string, businessAuthorized: boolean) =>
    post<TravelDocument>(
      'travel',
      businessAuthorized ? 'business-approval-detail' : 'approval-detail',
      { id, instanceId },
    ),
};
