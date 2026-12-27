import type { PageForm } from '@/types/api';

export const scriptStatusLabels = {
  PENDING: '待核实',
  SUCCESS: '成功',
  ERROR: '失败',
  TIMEOUT: '超时',
};
export const scriptStatusColors = {
  PENDING: 'processing',
  SUCCESS: 'success',
  ERROR: 'error',
  TIMEOUT: 'warning',
} as const;
export const scriptModeLabels = { ATOMIC: '原子事务', NON_ATOMIC: '非事务' };
export const scriptResultLabels = {
  COMMITTED: '已提交',
  ROLLED_BACK: '已回滚',
  UNKNOWN: '结果未知',
  NOT_APPLICABLE: '不适用',
};

export type ScriptStatus = keyof typeof scriptStatusLabels;
export type ScriptTransactionMode = keyof typeof scriptModeLabels;
export type ScriptTransactionResult = keyof typeof scriptResultLabels;

export interface ScriptExecutionForm {
  scriptId?: string;
  content: string;
  transactionMode: ScriptTransactionMode;
}

export interface ScriptExecutionResult {
  requestId: string;
  auditFailed: boolean;
  status: ScriptStatus;
  output: string;
  errorMessage?: string;
  executeDuration: number;
  truncated: boolean;
  transactionResult: ScriptTransactionResult;
}

export interface ScriptListForm extends PageForm {
  keyword?: string;
}

export interface ScriptListItem {
  id: string;
  version: number;
  number: string;
  name: string;
  description?: string;
  createTime?: string;
  updateTime?: string;
}

export interface ScriptDetail extends ScriptListItem {
  version: number;
  content: string;
}

export interface ScriptSaveForm {
  id?: string;
  version?: number;
  number: string;
  name: string;
  content: string;
  description?: string;
}

export interface ScriptLogListForm extends PageForm {
  requestId?: string;
  keyword?: string;
  status?: ScriptStatus;
  transactionMode?: ScriptTransactionMode;
  startTime?: string;
  endTime?: string;
}

export interface ScriptLogListItem {
  requestId: string;
  truncated: boolean;
  id: string;
  scriptId?: string;
  scriptName?: string;
  transactionMode: ScriptTransactionMode;
  executeStatus: ScriptStatus;
  executeDuration: number;
  transactionResult: ScriptTransactionResult;
  createName?: string;
  createIp?: string;
  createTime: string;
}

export interface ScriptLogDetail extends ScriptLogListItem {
  scriptContent: string;
  output?: string;
  errorMessage?: string;
}

export interface ScriptApiField {
  name: string;
  type: string;
  required: boolean;
  constraints: string[];
}

export interface ScriptApiParameter {
  name: string;
  type: string;
  required: boolean;
  fields: ScriptApiField[];
}

export interface ScriptApiMethod {
  name: string;
  signature: string;
  returnType: string;
  parameters: ScriptApiParameter[];
  example: string;
}

export interface ScriptApiService {
  beanName: string;
  className: string;
  methods: ScriptApiMethod[];
}
