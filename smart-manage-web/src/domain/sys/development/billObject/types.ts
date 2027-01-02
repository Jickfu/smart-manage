import type { BillObjectReference, MasterDataSettings, ObjectKind } from '../billRuntime/types';

export type BillOperation =
  | 'QUERY'
  | 'READ'
  | 'CREATE_DRAFT'
  | 'PREPARE_DRAFT'
  | 'ROW_RECEIPT'
  | 'REFERENCE'
  | 'WORKFLOW';

interface BillObject {
  objectKind?: ObjectKind;
  masterData?: MasterDataSettings | null;
  objectKey: string;
  name: string;
  version: number;
  definitionSource: 'CODE' | 'METADATA';
  operations: BillOperation[];
}

export interface BillObjectSummary extends BillObject {
  supportsPushReceipt?: boolean;
  domain: string;
  domainName: string;
  app: string;
  appName: string;
}

/** 目录只接收公开的业务描述，和可编辑设计稿及存储定义隔离。 */
export interface BillObjectField {
  id: string;
  key: string;
  name: string;
  type: string;
  required: boolean;
  writable: boolean;
  defaulted: boolean;
  /** 允许作为跨单据累计反写的接收字段。 */
  accumulator?: boolean;
  filterFieldId?: string | null;
  target: string | null;
  objectRef?: BillObjectReference | null;
  category: string | null;
  referenceProperties: string[];
  options: { value: string; label: string; disabled: boolean }[];
  maxLength: number | null;
  precision: number | null;
  scale: number | null;
}

export interface BillObjectDetail extends BillObject {
  fields: BillObjectField[];
  entries: {
    id: string;
    key: string;
    name: string;
    parentEntryId?: string | null;
    fields: BillObjectField[];
  }[];
}

export const sourceLabels = { CODE: '代码定义', METADATA: '设计器' };

const operationLabels: Record<BillOperation, string> = {
  QUERY: '查询',
  READ: '读取',
  CREATE_DRAFT: '创建草稿',
  PREPARE_DRAFT: '准备草稿',
  ROW_RECEIPT: '分录写入回执',
  WORKFLOW: '流程审批',
  REFERENCE: '引用',
};

export function describeOperations(operations: BillOperation[]) {
  return operations.map((operation) => operationLabels[operation]).join('、') || '仅结构描述';
}
