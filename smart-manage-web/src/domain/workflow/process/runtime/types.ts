export type InstanceStatus = 'RUNNING' | 'SUSPENDED' | 'ENDED';
export type Outcome = 'APPROVED' | 'REJECTED' | 'WITHDRAWN' | 'TERMINATED';
export type TaskStatus = 'TODO' | 'DONE' | 'CANCELLED';
export type TaskTab = 'TODO' | 'DONE' | 'STARTED';
export type Administration = 'suspend' | 'resume' | 'terminate';

export interface FlowInstance {
  id: string;
  number: string;
  businessType: string;
  businessId: string;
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

export interface FlowLog {
  id: string;
  instanceId: string;
  number: string;
  nodeId?: string;
  nodeName?: string;
  actorName?: string;
  action: string;
  opinion?: string;
  edgeId?: string;
  createTime: string;
}

export interface FlowTask {
  id: string;
  instanceId: string;
  number: string;
  businessId: string;
  businessType: string;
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
export interface FlowNotice {
  id: string;
  instanceId: string;
  number: string;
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
