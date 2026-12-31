import type { DataExportLayout } from '@/domain/common/dataExchange/DataExchangeActions';
import type { ListPageQueryParams } from '@/domain/common/page/list/useListPageQuery';
import type { BillVersion, TreeRange } from '../billRuntime/types';

export interface ExchangeRevision extends BillVersion {
  expectedOrgId: string;
}

export interface ExchangeColumn {
  key: string;
  title: string;
}

export interface ColumnOption extends ExchangeColumn {
  required: boolean;
  description: string;
}

export interface ExchangeCatalog {
  columns: ColumnOption[];
  limit: number;
  maxColumns: number;
}

export interface ExchangeTemplate extends ExchangeRevision {
  layout: DataExportLayout;
  columns: ExchangeColumn[];
}

export type ExportScope = ListPageQueryParams & TreeRange;
export type ExportRequest = ExchangeTemplate & ExportScope & { ids?: string[] };

export interface ImportRequest {
  file: File;
  requestId: string;
  options: ExchangeTemplate;
}

export interface ImportResult {
  pending: boolean;
  committedRows: string[];
  total: number;
  success: number;
  failed: number;
  errors: string[];
  warnings: string[];
}

export interface ImportTarget {
  revision: ExchangeRevision;
  name: string;
  onImported: () => Promise<void>;
}
