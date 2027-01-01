import type { BillDefinition } from '../../billRuntime/types';
import type { Revision } from '../types';

export interface HistoryEntry {
  publishedVersion: number;
  name: string;
  publisher: string | null;
  publishedAt: string;
  source: string;
  restoredFrom: number[];
}
export interface DesignHistory {
  version: number;
  publishedVersion: number;
  releases: HistoryEntry[];
  restoredFrom: number[];
}
export interface PhysicalItem {
  kind: 'TABLE' | 'COLUMN' | 'CONSTRAINT' | 'INDEX';
  name: string;
  key: string | null;
  tableName: string;
  column: string | null;
  published: string | null;
  actual: string | null;
  candidate: string | null;
  drift: boolean;
}
export interface HistoryChange {
  path: string;
  label: string;
  base: string;
  local: string;
  incoming: string;
  action: 'HISTORY' | 'CONFLICT';
}
export interface HistoryPreview {
  definition: BillDefinition;
  changes: HistoryChange[];
  physical: PhysicalItem[];
  version: number;
  publishedVersion: number;
}
export type HistoryTarget = { objectKey: string; sourceVersion: number };
export type RestoreRequest = Revision &
  HistoryTarget & { publishedVersion: number; paths: string[] };
