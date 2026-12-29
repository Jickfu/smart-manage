export type InstanceStatus = 'RUNNING' | 'SUSPENDED' | 'ENDED';
export type Outcome = 'APPROVED' | 'REJECTED' | 'WITHDRAWN' | 'TERMINATED';
export type TaskStatus = 'TODO' | 'DONE' | 'CANCELLED';
export type TaskTab = 'TODO' | 'DONE' | 'STARTED';
export type Administration = 'suspend' | 'resume' | 'terminate';

export interface WorkflowDocument {
  businessType: string;
  businessId: string;
  /** 审批轮次提交时的原单编号。 */
  number: string;
  /** 当前编号变更且有原单读取权限时返回。 */
  currentNumber?: string | null;
}

export interface FlowInstance extends WorkflowDocument {
  id: string;
  orgId: string;
  applicantId: string;
  applicantName: string;
  round: number;
  definitionName: string;
  publishedVersion: number;
  status: InstanceStatus;
  outcome?: Outcome;
  currentNodeId?: string;
  currentNodeName?: string;
  reason?: string;
  receipt?: string;
  version: number;
  createTime: string;
  updateTime: string;
}

export interface FlowLog extends WorkflowDocument {
  id: string;
  instanceId: string;
  nodeId?: string;
  nodeName?: string;
  actorName?: string;
  action: string;
  opinion?: string;
  edgeId?: string;
  createTime: string;
}

export interface FlowTask extends WorkflowDocument {
  id: string;
  instanceId: string;
  orgId: string;
  nodeName: string;
  nodeId: string;
  nodeType: string;
  applicantName: string;
  assigneeId?: string;
  assigneeName?: string;
  status: TaskStatus;
  opinion?: string;
  approved?: boolean;
  version: number;
  createTime: string;
}

export type NoticeStatus = 'WAITING' | 'SENT' | 'FAILED' | 'CANCELLED';
export interface FlowNotice extends WorkflowDocument {
  id: string;
  instanceId: string;
  recipientId: string;
  recipientName: string;
  taskId?: string;
  status: NoticeStatus;
  attempts: number;
  nextTime?: string;
  version: number;
  createTime: string;
}

export interface InstanceDetail extends FlowInstance {
  approvalViewKey?: string | null;
  /** 管理详情按提交时命中的方案及修订号追溯，修订号从 0 开始。 */
  bindingId?: string;
  bindingRevision?: number;
  model: string;
  logs: FlowLog[];
  tasks: FlowTask[];
  canWithdraw: boolean;
  myTaskId?: string;
}

export interface VersionedIntent {
  id: string;
  version: number;
  requestId: string;
}
export interface CompleteIntent extends VersionedIntent {
  approved: boolean;
  opinion: string;
}
