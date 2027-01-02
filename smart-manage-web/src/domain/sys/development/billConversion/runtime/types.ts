export interface BillIdentity {
  objectKey: string;
  id: string;
  expectedOrgId: string;
}

export interface PushSource extends BillIdentity {
  version: number;
  businessDate: string;
}

export interface DrawTarget {
  targetKey: string;
  expectedOrgId: string;
}

export interface DrawOption {
  ruleId: string;
  publishedVersion: number;
  name: string;
  number: string;
  sourceKey: string;
  sourceName: string;
  grouped?: boolean;
  append?: boolean;
}

export type DrawRule = DrawTarget & Pick<DrawOption, 'ruleId' | 'publishedVersion'>;

export type DrawSource = {
  id: string;
  version: number;
  number: string;
  bizDate: string;
  billStatus: string;
};

export interface QuantityRow {
  id: string;
  position: number;
  label: string;
  quantity: string;
  used: string;
  remaining: string;
}

export interface QuantityEntry {
  sourceEntryId: string;
  sourceEntryName: string;
  targetEntryId: string;
  targetEntryName: string;
  fieldName: string;
  precision: number;
  scale: number;
  rows: QuantityRow[];
}

export interface PushQuantity {
  sourceEntryId: string;
  sourceRowId: string;
  quantity: string;
}

export interface PushOption {
  ruleId: string;
  publishedVersion: number;
  name: string;
  targetKey: string;
  targetName: string;
  allowRepeat: boolean;
  hasWriteback: boolean;
  quantityEntries?: QuantityEntry[];
  distribution?: {
    append: boolean;
    merge: boolean;
    targetVersion: number;
    parameters: DistributionParameter[];
  };
}

export interface PushCommand extends PushSource {
  ruleId: string;
  publishedVersion: number;
  requestId: string;
  quantities?: PushQuantity[];
}

export interface RelatedBill {
  objectKey: string;
  id: string;
  name: string;
  number: string;
  editable: boolean;
}

export interface PushResult extends RelatedBill {
  replayed: boolean;
}

export interface BillRelation extends RelatedBill {
  relationId: string;
  direction: 'UPSTREAM' | 'DOWNSTREAM';
  deleted: boolean;
  ruleName: string;
  publishedVersion: number;
  createdAt: string;
  rows: {
    sourceEntryName: string;
    sourceRowId: string;
    targetEntryName: string;
    targetRowId: string;
    quantity?: string | null;
    originalQuantity?: string | null;
    deleted: boolean;
  }[];
}

export interface DistributionParameter {
  fieldId: string;
  name: string;
  scope: string;
  type: string;
}
export interface AllocationSource {
  bizDate?: string;
  id: string;
  number: string;
  version: number;
}
export interface BatchCommand {
  objectKey: string;
  expectedOrgId: string;
  ruleId: string;
  publishedVersion: number;
  businessDate: string;
  requestId: string;
  targetId?: string;
  targetVersion?: number;
  parts: Array<{
    id: string;
    version: number;
    rowId: string;
    quantity: string;
    parameters: Record<string, string>;
    mergeRowId?: string;
  }>;
  confirmation?: string;
}
export interface BatchResult {
  confirmation?: string;
  groups: Array<{
    businessDate: string;
    preview: {
      head: import('../types').CandidateData;
      entries: Record<string, import('../types').CandidateData[]>;
    };
    allocations: number[][];
  }>;
  receipts: PushResult[];
  unavailableCount: number;
}
