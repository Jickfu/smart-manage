import type { ApprovalFieldHint } from '@/domain/common/bill/approvalFields';

export type FieldType = 'NUMBER' | 'TEXT';
export interface BusinessLocation {
  domainId: string;
  domainName: string;
  domainSeq: number;
  appId: string;
  appName: string;
  appSeq: number;
  featureId: string;
  featureName: string;
  featureSeq: number;
}

/** 条件编辑和试算共享字段声明，候选单据无需伪造已发布业务的功能目录信息。 */
export type BusinessFields = Pick<
  Business,
  'key' | 'conditionFields' | 'conditionLabels' | 'detailFields' | 'detailLabels' | 'fieldHints'
>;

export interface Business extends BusinessLocation {
  revision?: string | null;
  directoryHidden?: boolean;
  /** 隐藏后只能凭已有流程定义查询本单据的服务，不写入流程图。 */
  boundDefinitionId?: string;
  key: string;
  name: string;
  featureKey: string;
  conditionFields: Record<string, FieldType>;
  conditionLabels?: Record<string, string>;
  detailFields?: Record<string, Record<string, FieldType>>;
  detailLabels?: Record<string, string>;
  fieldHints?: Record<string, ApprovalFieldHint>;
  services?: BusinessService[];
}
export interface ServiceParameter {
  key: string;
  name: string;
  type: FieldType;
  required: boolean;
}
export interface BusinessService extends BusinessLocation {
  revision?: string | null;
  /** 提供方业务标识与服务编码共同确定身份，不同单据可以声明同名服务。 */
  key: string;
  owner: string;
  ownerName: string;
  code: string;
  name: string;
  privateToDocument: boolean;
  writes: boolean;
  inputs: ServiceParameter[];
  output?: ServiceParameter | null;
}
export type ServiceInput = { value: string } | { variable: string };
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
  | 'service';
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
  service?: string;
  serviceRevision?: string;
  serviceInputs?: Record<string, ServiceInput>;
  serviceOutput?: string;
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
export const FLOW_SCHEMA_VERSION = 2;
export interface FlowModel {
  approvalViewKey?: string;
  businessRevision?: string;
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
