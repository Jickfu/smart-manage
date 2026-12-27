export type FieldType = 'NUMBER' | 'TEXT';
export interface Business {
  directoryHidden?: boolean;
  key: string;
  name: string;
  featureKey: string;
  domainId: string;
  domainName: string;
  domainSeq: number;
  appId: string;
  appName: string;
  appSeq: number;
  featureId: string;
  featureName: string;
  featureSeq: number;
  conditionFields: Record<string, FieldType>;
  conditionLabels?: Record<string, string>;
  detailFields?: Record<string, Record<string, FieldType>>;
  detailLabels?: Record<string, string>;
  requiredAction?: string;
}
export interface Variable {
  key: string;
  name: string;
  type: FieldType;
  source?: string;
  defaultValue?: string;
  allowNotice?: boolean;
}
export type Operator = 'EQ' | 'NE' | 'GT' | 'GE' | 'LT' | 'LE' | 'EMPTY' | 'NOT_EMPTY';
export interface Rule {
  field: string;
  operator: Operator;
  value?: string;
  valueField?: string;
}
export type DetailAggregate = 'ANY' | 'ALL' | 'COUNT' | 'SUM' | 'MIN' | 'MAX';
export interface DetailRule {
  collection: string;
  aggregate: DetailAggregate;
  filter?: Condition;
  field?: string;
  operator?: Operator;
  value?: string;
}
export interface Condition {
  logic: 'AND' | 'OR';
  rules: (Rule | Condition | DetailRule)[];
}
export type NodeType =
  | 'start'
  | 'end'
  | 'approval'
  | 'gateway'
  | 'message'
  | 'manual'
  | 'script'
  | 'action';
export type ApprovalMode = 'FIRST' | 'ANY' | 'ALL' | 'RATIO';
export interface Point {
  x: number;
  y: number;
}
export interface FlowNode extends Point {
  id: string;
  name: string;
  type: NodeType;
  userIds?: string[];
  roleIds?: string[];
  leaders?: boolean;
  displayNames?: Record<string, string>;
  participantVariable?: string;
  mode?: ApprovalMode;
  numerator?: number;
  denominator?: number;
  message?: string;
  enterMessage?: string;
  leaveMessage?: string;
  messageTemplate?: boolean;
  enterMessageTemplate?: boolean;
  leaveMessageTemplate?: boolean;
  script?: string;
  action?: string;
  output?: string;
}
export interface FlowEdge {
  id: string;
  source: string;
  target: string;
  sourcePort?: string;
  targetPort?: string;
  label: string;
  priority: number;
  isDefault: boolean;
  condition?: Condition;
  vertices?: Point[];
}
export const FLOW_SCHEMA_VERSION = 1;
export interface FlowModel {
  schemaVersion: typeof FLOW_SCHEMA_VERSION;
  nodes: FlowNode[];
  edges: FlowEdge[];
  variables?: Variable[];
}
export interface Draft {
  code: string;
  name: string;
  businessType: string;
  model: FlowModel;
}
export interface WorkflowAudit {
  createUserName?: string;
  createTime?: string;
  updateUserName?: string;
  updateTime?: string;
}
export interface Definition extends Omit<Draft, 'model'>, WorkflowAudit {
  boundBusiness?: Business | null;
  id: string;
  model: string;
  version: number;
  publishedVersion?: number;
  automationAuthorized?: boolean | null;
}
export interface Trace {
  nodeIds: string[];
  edgeIds: string[];
}
