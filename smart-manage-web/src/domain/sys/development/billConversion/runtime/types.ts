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

export interface PushOption {
  ruleId: string;
  publishedVersion: number;
  name: string;
  targetKey: string;
  targetName: string;
  allowRepeat: boolean;
  hasWriteback: boolean;
}

export interface PushCommand extends PushSource {
  ruleId: string;
  publishedVersion: number;
  requestId: string;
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
    deleted: boolean;
  }[];
}
