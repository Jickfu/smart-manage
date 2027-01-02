export type ReportStatus = 'A' | 'B' | 'C';

export interface ReportField {
  id: string;
  name: string;
  type: 'INTEGER' | 'DECIMAL';
  scale: number;
}

export type ReportColumn = Omit<ReportField, 'type'> & { type: string };
export type ReportEntry = {
  id: string | null;
  name: string;
  parentEntryId?: string | null;
  parentQuantityFieldId?: string | null;
  quantityFieldId?: string | null;
  fields: ReportColumn[];
};
export type ReportRule = { number: string; entryId: string; fieldId: string };
export interface LineReport {
  mode: 'DETAIL' | 'PROGRESS' | 'ALLOCATION';
  entryId: string;
  columns: string[];
  unitFieldId?: string;
  ruleNumber?: string;
  measuredEntryId?: string;
  measureFieldId?: string;
  sortFieldId?: string;
  descending: boolean;
  drill: boolean;
}
export interface ReportSource {
  code?: boolean;
  entries?: ReportEntry[];
  rules?: ReportRule[];
  objectKey: string;
  name: string;
  version: number;
  workflow: boolean;
  fields: ReportField[];
}

export interface ReportCatalog {
  sources: ReportSource[];
  reports: { reportKey: string; name: string; version: number; hasValue: boolean }[];
}

export interface ReportDefinition {
  lines?: LineReport;
  reportKey: string;
  name: string;
  objectKey: string;
  sourceVersion: number;
  fieldId?: string | null;
  fieldType?: ReportField['type'] | null;
  scale?: number | null;
  unit?: string | null;
  grouping: 'STATUS' | 'MONTH';
  statuses: ReportStatus[];
  period: 'MONTH' | 'YEAR';
}

export interface HomeCard {
  reportKey: string;
  title: string;
  kind: 'COUNT' | 'TOTAL' | 'CHART';
  span: 1 | 2 | 3 | 4;
}
export interface HomeLayout {
  cards: HomeCard[];
}

export interface Design<Definition> {
  released?: Definition | null;
  version: number;
  publishedVersion: number;
  changed: boolean;
  definition: Definition;
}

export type ReportDesign = Design<ReportDefinition> & { id: string };
export type SaveReport = Pick<ReportDesign, 'definition'> &
  Partial<Pick<ReportDesign, 'id' | 'version'>> & { workspaceGroupId?: string };
export type HomeDesign = Design<HomeLayout>;

export interface ReportFilter {
  terms?: Record<string, string>;
  keyword?: string;
  progress?: 'OPEN' | 'DONE';
  startDate?: string;
  endDate?: string;
  status?: ReportStatus;
}

export interface ReportQuery extends ReportFilter {
  reportKey: string;
}

export interface ReportGroup {
  key: string;
  count: number;
  total?: string | null;
}

export type ReportLineRow = {
  billId: string;
  lineId: string;
  group: string;
  unit: string;
  cells: Record<string, string | null>;
};
export interface ReportResult {
  queriedAt?: string;
  table?: {
    columns: { id: string; title: string; numeric: boolean }[];
    rows: ReportLineRow[];
    subtotals: { unit: string; count: number; totals: Record<string, string | null> }[];
  };
  definition: ReportDefinition;
  version: number;
  startDate: string;
  endDate: string;
  summary: { count: number; total?: string | null; groups: ReportGroup[]; workflow: boolean };
}

export interface DetailQuery extends ReportQuery {
  version: number;
  startDate: string;
  endDate: string;
  groupKey: string;
  pageNum: number;
  pageSize: number;
}

export interface ReportRow {
  id: string;
  number: string;
  bizDate: string;
  status: ReportStatus;
  value?: string | null;
}
