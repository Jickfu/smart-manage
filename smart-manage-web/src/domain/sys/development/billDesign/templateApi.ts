import request from '@/api/request';
import type { Result } from '@/types/api';
import type { BillDefinition, ObjectKind } from '../billRuntime/types';
import type { Revision } from './types';

export const coverages = { APPLICATION: '来源应用', DOMAIN: '来源领域', ALL: '全部应用' } as const;

export interface BillTemplate {
  number: string;
  name: string;
  description: string;
  coverage: keyof typeof coverages;
  sourceKey: string;
  revision: number;
  publishedVersion: number;
  objectKind: ObjectKind;
  enabled: boolean;
  version: number;
  consumers: string[];
}

export type TemplateSource =
  | { number: string; revision: number }
  | { sourceKey: string; revision: number };
export interface CopyOption {
  objectKey: string;
  name: string;
  objectKind: ObjectKind;
  publishedVersion: number;
}
export interface CopyTarget {
  objectKey: string;
  name: string;
  tables: Record<string, string>;
}
export type ConflictChoices = Record<string, 'LOCAL' | 'TEMPLATE'>;
export interface TemplateChange {
  path: string;
  base: string;
  local: string;
  incoming: string;
  action: 'LOCAL' | 'TEMPLATE' | 'CONFLICT' | 'SAME';
}
export interface TemplateReview {
  sourceKey: string | null;
  publishedVersion: number;
  number?: string | null;
  adopted?: number | null;
  pending?: number | null;
  revision?: number | null;
  message?: string | null;
  changes: TemplateChange[];
  newTables: { id: string; name: string; tableName: string; conflictPath?: string | null }[];
}
type Publish = Pick<
  BillTemplate,
  'number' | 'name' | 'description' | 'coverage' | 'sourceKey' | 'publishedVersion'
> & { version?: number };

const path = '/sys/development/bill-design/';
function post<Data>(operation: string, form: unknown, signal?: AbortSignal) {
  return request
    .post<Result<Data>>(path + operation, form, { signal })
    .then((response) => response.data.data);
}
export const templateApi = {
  list: (signal?: AbortSignal) => post<BillTemplate[]>('templates', {}, signal),
  sources: (signal?: AbortSignal) => post<CopyOption[]>('copySources', {}, signal),
  preview: (source: TemplateSource, signal?: AbortSignal) =>
    post<{ definition: BillDefinition; dependencies: string[] }>('previewTemplate', source, signal),
  publish: (command: Publish) => post<void>('publishTemplate', command),
  status: (command: Pick<BillTemplate, 'number' | 'version' | 'enabled'>) =>
    post<void>('templateStatus', command),
  copy: (command: CopyTarget & { source: TemplateSource; workspaceGroupId?: string }) =>
    post<void>('copyDesign', command),
  review: (command: Revision, signal?: AbortSignal) =>
    post<TemplateReview>('reviewTemplate', command, signal),
  apply: (
    command: Revision & {
      revision: number;
      choices: ConflictChoices;
      tables: Record<string, string>;
    },
  ) => post<void>('applyTemplate', command),
};
