/** path 是稳定字段 ID、可公开的 .name/.number 投影，或带 sys: 前缀的系统字段。 */
export interface BillListColumn {
  id: string;
  path: string;
  title?: string | null;
  width?: number | null;
  fixed?: 'left' | 'right' | null;
  align?: 'left' | 'center' | 'right' | null;
  format?: 'number' | 'tags' | 'date' | null;
  aggregate?: 'FIRST' | 'SUM' | 'MIN' | 'MAX' | null;
  link?: boolean | null;
  sortable?: boolean | null;
  filterable?: boolean | null;
  hidden?: boolean | null;
}

export interface BillListFilter {
  path: string;
  operator: string;
  values: string[];
}

export interface BillListView {
  columns: BillListColumn[];
  quick: string[];
  match?: 'EQ' | 'CONTAINS' | 'STARTS_WITH' | null;
  common: string[];
  advanced: string[];
  fixedFilters: BillListFilter[];
  defaultFilters: BillListFilter[];
  detailId?: string | null;
  sortId?: string | null;
  sortOrder?: 'ASC' | 'DESC' | null;
  separateRows?: boolean | null;
}
