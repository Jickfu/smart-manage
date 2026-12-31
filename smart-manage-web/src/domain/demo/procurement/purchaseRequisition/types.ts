import type { PageForm } from '@/types/api';
import type { BusinessAttachment } from '@/domain/common/attachment/types';

export interface PurchaseRequisitionEntry {
  id?: string;
  materialName: string;
  specification?: string;
  unit: string;
  /** 与服务端 numeric(19,6) 一致，禁止经过 JS 浮点数中转。 */
  quantity: string;
  requiredDate?: string;
  remark?: string;
  sort?: number;
}

export interface PurchaseRequisitionListForm extends PageForm {
  keyword?: string;
  billStatus?: string;
}

export interface PurchaseRequisitionListVO {
  id: string;
  orgId: string;
  version: number;
  number: string;
  subject: string;
  bizDate: string;
  requiredDate?: string;
  billStatus: string;
  createTime?: string;
}

export interface PurchaseRequisitionDeleteForm {
  id: string;
  version: number;
}

export interface PurchaseRequisitionDetailVO {
  id: string;
  version: number;
  number: string;
  subject: string;
  orgId: string;
  applicantId: string;
  bizDate: string;
  requiredDate?: string;
  reason?: string;
  billStatus: string;
  createTime?: string;
  updateTime?: string;
  entries: PurchaseRequisitionEntry[];
  attachments: BusinessAttachment[];
}

export interface PurchaseRequisitionCreateNewDataVO {
  orgId: string;
  applicantId: string;
  bizDate: string;
  entries: PurchaseRequisitionEntry[];
  attachments: BusinessAttachment[];
}

export interface PurchaseRequisitionSaveForm {
  id?: string;
  version?: number;
  expectedOrgId?: string;
  subject: string;
  bizDate: string;
  requiredDate?: string;
  reason?: string;
  attachmentIds?: string[];
  attachmentUploadSessions?: Record<string, string>;
  removedEntryIds?: string[];
  entries: PurchaseRequisitionEntry[];
}

export type PurchaseRequisitionSubmitForm = PurchaseRequisitionSaveForm;

export interface PurchaseRequisitionHomeSummaryVO {
  statusCounts: Record<string, number>;
  recent: PurchaseRequisitionListVO[];
}
