import type { BusinessAttachment } from '../../../common/attachment/types';
import type { FieldGridColumns } from '@/domain/common/page/edit/fieldGridColumns';
import type { BillNumbering } from './numbering';
import type { BillRule } from './businessRules';
import type { BillFieldRules } from './fieldTypes';
import type { BillListView } from './listTypes';

/** 跨对象只能访问已选的单头属性。id 是目标字段稳定标识形成的属性路径。 */
export interface BillReferenceProperty {
  id: string;
  name: string;
  type: string;
}

export interface BillObjectReference {
  leafOnly?: boolean;
  objectKey: string;
  version: number;
  nameFieldId?: string | null;
  properties: BillReferenceProperty[];
}

export type BillOption = {
  id: string;
  name: string;
  number?: string;
  disabled?: boolean;
  properties?: Record<string, string | null>;
};

/** 设计稿与运行时共享的业务语义。物理存储名称只在设计态出现。 */
export interface BillField {
  /** 运行时由当前组织和角色决定，未限制的字段仍遵循单据自身规则。 */
  access?: 'HIDDEN' | 'READ_ONLY' | null;
  id: string;
  key: string;
  name: string;
  type:
    | 'TEXT'
    | 'INTEGER'
    | 'DECIMAL'
    | 'BOOLEAN'
    | 'DATE'
    | 'DATETIME'
    | 'BASIC'
    | 'USER'
    | 'ORG'
    | 'ENUM'
    | 'MULTI_ENUM'
    | 'REFERENCE'
    | 'MULTI_REFERENCE';
  column?: string | null;
  required?: boolean | null;
  maxLength?: number | null;
  precision?: number | null;
  scale?: number | null;
  options?: { value: string; label: string; disabled?: boolean | null }[] | null;
  target?: 'USER' | 'ORG' | 'BASIC' | 'APP' | 'BILL' | null;
  objectRef?: BillObjectReference | null;
  rules?: BillFieldRules | null;
  category?: string | null;
}
export interface BillEntity {
  parentEntryId?: string | null;
  parentQuantityFieldId?: string | null;
  quantityFieldId?: string | null;
  id: string;
  key: string;
  name: string;
  tableName?: string | null;
  fields: BillField[];
}
export interface BillInputOptions {
  help?: string | null;
  prefix?: string | null;
  suffix?: string | null;
  rows?: number | null;
  autoSize?: boolean | null;
  showCount?: boolean | null;
  groupDigits?: boolean | null;
  step?: string | null;
  presentation?: 'select' | 'inline' | 'checkbox' | 'switch' | null;
}

export interface BillControl {
  input?: BillInputOptions | null;
  id: string;
  type: 'Flex' | 'Card' | 'FieldPanel' | 'EntryTable' | 'Field';
  title?: string | null;
  fieldId?: string | null;
  entityId?: string | null;
  children?: BillControl[] | null;
  direction?: 'row' | 'column' | null;
  wrap?: boolean | null;
  gap?: number | null;
  grow?: number | null;
  justify?: 'start' | 'center' | 'end' | 'space-between' | null;
  align?: 'start' | 'center' | 'end' | 'stretch' | null;
  maxColumns?: FieldGridColumns | null;
  columnSpan?: 2 | 3 | null;
  fullWidth?: boolean | null;
  multiline?: boolean | null;
  placeholder?: string | null;
  width?: number | null;
  fontSize?: number | null;
  bold?: boolean | null;
  collapsible?: boolean | null;
  defaultCollapsed?: boolean | null;
  valueColor?: string | null;
  valueBackground?: string | null;
  valueAlign?: 'left' | 'center' | 'right' | null;
  valueFontSize?: number | null;
  color?: string | null;
}
export interface BillBinding {
  entityId?: string | null;
  id: string;
  key: string;
  triggerId?: string | null;
  event: string;
  enabled: boolean;
  bindings: Record<string, string>;
}
export type ObjectKind = 'BILL' | 'MASTER_DATA';
export interface MasterDataSettings {
  structure: 'FLAT' | 'GROUPED' | 'TREE';
  scope: 'ORGANIZATION' | 'GLOBAL';
  groupFieldId?: string | null;
  lookupFields: string[];
}
export interface MasterDataNode {
  id: string;
  parentId?: string | null;
  number: string;
  name: string;
  enabled: boolean;
}
export interface MasterDataTree {
  objectKind: ObjectKind;
  structure: MasterDataSettings['structure'];
  nodes: MasterDataNode[];
  columns: (BillReferenceProperty & Pick<BillField, 'options'>)[];
}
export interface ReferenceTreeSource {
  fieldId: string;
  list: boolean;
  filterValue?: unknown;
}
export interface TreeRange {
  treeNodeId?: string;
  includeNode?: boolean;
  includeChildren?: boolean;
}
export interface BillAttachmentSpec {
  title: string;
  collapsed: boolean;
  requiredOnSubmit: boolean;
  maxCount?: number | null;
  showUploader: boolean;
  showTime: boolean;
  allowRemark: boolean;
}

export interface BillDataPolicy {
  selfField?: string | null;
  actions: string[];
}

export interface BillActionInput {
  kind: 'FIELD' | 'SUM' | 'LITERAL' | 'CONTEXT' | 'OUTPUT';
  source?: string;
  property?: string;
  literal?: string | boolean;
}

export interface BillActionStep {
  id: string;
  handler: string;
  entityId: string;
  when?: import('./fieldTypes').Condition | null;
  inputs: Record<string, BillActionInput>;
  outputs: Record<string, string>;
}

export interface BillActionResult {
  id: string;
  executionId?: string | null;
  success: boolean;
  message: string;
  changes: {
    entity: string;
    parentPosition?: number;
    position?: number;
    field: string;
    value: unknown;
    inserted: boolean;
  }[];
}

export interface BillButtonCommand {
  id: string;
  name: string;
  enabled?: boolean;
  operation: 'save' | 'submit' | 'delete' | 'enable' | 'disable' | 'custom' | 'validate';
  enabledWhen?: import('./fieldTypes').Condition | null;
  positions: ('edit' | 'list' | 'row')[];
  icon?: 'save' | 'check' | 'edit' | 'sync' | 'delete' | 'play' | null;
  handler?: string | null;
  batchMode?: 'EACH' | 'GROUP' | null;
  notifyAfterCommit?: boolean | null;
  steps?: BillActionStep[] | null;
  preview?: boolean;
  bindings?: Record<string, string> | null;
}
export interface BillDefinition {
  commands?: BillButtonCommand[] | null;
  rules?: BillRule[] | null;
  numbering?: BillNumbering | null;
  automaticNumber?: boolean | null;
  attachments?: BillAttachmentSpec | null;
  dataPolicy?: BillDataPolicy | null;
  sourceLockedFields?: string[] | null;
  objectKind?: ObjectKind;
  masterData?: MasterDataSettings | null;
  objectKey: string;
  name: string;
  entities: BillEntity[];
  layout: BillControl;
  listView?: BillListView | null;
  listFields: string[];
  operations: string[];
  workflowEnabled?: boolean;
  plugins: BillBinding[];
}
export interface PublishedBill {
  orgId: string;
  publishedVersion: number;
  definition: BillDefinition;
  permissions: string[];
}
export interface BillVersion {
  objectKey: string;
  publishedVersion: number;
}
export type BillValues = Record<string, string | string[] | boolean | null>;
export interface BillRow {
  clientKey?: string;
  parentRowId?: string | null;
  parentRowKey?: string;
  id?: string;
  values: BillValues;
  labels?: Record<string, string>;
}
export type BillRowAction = 'save' | 'submit' | 'delete' | 'push';
export interface BillRecord extends BillRow {
  rowActions?: BillRowAction[] | null;
  attachments?: BusinessAttachment[] | null;
  retainedAttachmentIds?: string[] | null;
  lockedFields?: string[] | null;
  id: string;
  currentInstanceId?: string;
  version: number;
  number: string;
  bizDate?: string;
  billStatus?: string;
  parentId?: string | null;
  enabled?: boolean;
  entries: Record<string, BillRow[]>;
}
