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
