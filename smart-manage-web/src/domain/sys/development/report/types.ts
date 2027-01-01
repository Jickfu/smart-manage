export type ReportStatus = 'A' | 'B' | 'C';

export interface ReportField {
  id: string;
  name: string;
  type: 'INTEGER' | 'DECIMAL';
  scale: number;
}

export interface ReportSource {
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

export interface ReportResult {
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
