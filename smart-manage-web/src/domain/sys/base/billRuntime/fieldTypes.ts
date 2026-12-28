/** 条件和联动只读取同一实体内的稳定字段标识，分录逐行计算。 */
export interface Condition {
  fieldId: string;
  operator: 'EQ' | 'NE' | 'EMPTY' | 'NOT_EMPTY' | 'CONTAINS';
  value?: string | boolean | null;
}

export interface Filter {
  attribute: 'id' | 'number' | 'name' | 'member';
  operator: 'EQ' | 'CONTAINS' | 'PREFIX';
  value?: string | null;
  fieldId?: string | null;
}

export interface BillFieldRules {
  minLength?: number | null;
  min?: string | null;
  max?: string | null;
  minFieldId?: string | null;
  maxFieldId?: string | null;
  defaultValue?: string | boolean | string[] | null;
  defaultSource?: 'FIXED' | 'USER' | 'ORG' | 'BIZ_DATE' | 'FIELD' | null;
  defaultFieldId?: string | null;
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
}
