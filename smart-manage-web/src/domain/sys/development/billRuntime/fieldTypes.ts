/** 目录和设计器共用已经支持的字段类型名称，代码单据额外类型不进设计器工具箱。 */
export const fieldTypes = {
  TEXT: '文本',
  INTEGER: '整数',
  DECIMAL: '金额',
  DATE: '日期',
  DATETIME: '日期时间',
  BOOLEAN: '布尔',
  ENUM: '枚举',
  MULTI_ENUM: '多选枚举',
  BASIC: '通用基础资料',
  REFERENCE: '普通基础资料',
  MULTI_REFERENCE: '多选基础资料',
  USER: '用户',
  ORG: '组织',
} as const;

export const baseReferenceProperties = [
  { id: 'id', name: '标识', type: 'TEXT' },
  { id: 'number', name: '编码', type: 'TEXT' },
  { id: 'name', name: '名称', type: 'TEXT' },
] as const;

/** 条件和联动只读取同一实体内的稳定字段标识，分录逐行计算。 */
export interface Condition {
  fieldId: string;
  operator: 'EQ' | 'NE' | 'EMPTY' | 'NOT_EMPTY' | 'CONTAINS';
  value?: string | boolean | null;
}

export interface Filter {
  attribute: string;
  operator: 'EQ' | 'CONTAINS' | 'PREFIX';
  value?: string | null;
  fieldId?: string | null;
}

/** 过滤目标取公开属性，前提条件的左值取本单字段。右值使用固定值或本单字段及其公开属性。 */
export interface ReferenceTerm {
  attribute: string;
  operator: 'EQ' | 'NE' | 'CONTAINS' | 'PREFIX' | 'GT' | 'GE' | 'LT' | 'LE' | 'EMPTY' | 'NOT_EMPTY';
  value?: string | null;
  fieldId?: string | null;
  property?: string | null;
}

export interface ReferenceGroup {
  match: 'ALL' | 'ANY';
  conditions: ReferenceTerm[];
  groups?: ReferenceGroup[] | null;
}

export interface ReferenceBranch {
  name: string;
  enabled: boolean;
  when: ReferenceGroup;
  thenGroup?: ReferenceGroup | null;
  elseGroup?: ReferenceGroup | null;
}

export interface ReferenceSelection {
  base?: ReferenceGroup | null;
  branches?: ReferenceBranch[] | null;
  applyToList?: boolean | null;
}

export interface BillFieldRules {
  minLength?: number | null;
  min?: string | null;
  max?: string | null;
  minFieldId?: string | null;
  maxFieldId?: string | null;
  defaultValue?: string | boolean | string[] | null;
  defaultSource?: 'FIXED' | 'USER' | 'ORG' | 'BIZ_DATE' | 'FIELD' | 'REFERENCE' | null;
  defaultFieldId?: string | null;
  referenceProperty?: string | null;
  onlyEmpty?: boolean | null;
  sumFieldId?: string | null;
  readOnly?: boolean | null;
  hidden?: boolean | null;
  submitRequired?: boolean | null;
  visibleWhen?: Condition | null;
  requiredWhen?: Condition | null;
  readOnlyWhen?: Condition | null;
  minCount?: number | null;
  maxCount?: number | null;
  display?: 'name' | 'number' | 'both' | null;
  filter?: Filter | null;
  selection?: ReferenceSelection | null;
  /** 运行页只接收所需的字段标识，表达式由服务端保管。 */
  selectionInputs?: Record<string, boolean> | null;
  selectionForList?: boolean | null;
}
