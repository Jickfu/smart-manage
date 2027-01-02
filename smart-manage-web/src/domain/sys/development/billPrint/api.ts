import request from '@/api/request';
import type { Result } from '@/types/api';
import type { FileArtifactReference } from '@/domain/common/fileArtifactApi';
import type { ReportQuery } from '../report/types';

export interface PrintTemplate {
  key: string;
  name: string;
  sourceKey: string;
  sourceVersion: number;
  purpose: 'BILL' | 'REPORT';
  enabled: boolean;
  preferred: boolean;
  paper: 'A4' | 'A5';
  landscape: boolean;
  margin: number;
  fontSize: number;
  rowHeight: number;
  title: string;
  footer: string;
  watermark: string;
  repeatHeader: boolean;
  pagePerBill: boolean;
  pagePerGroup: boolean;
  hideEmpty: boolean;
  subtotal: boolean;
  head: string[];
  entryId?: string | null;
  columns: string[];
  childId?: string | null;
  children: string[];
  widths?: Record<string, number>;
  barcodeField?: string;
  qrField?: string;
  logoPng?: string;
}
export type PrintDraft = { version: number; definition: PrintTemplate; restoreVersion?: number };
export type PrintDesign = PrintDraft & {
  publishedVersion: number;
  changed: boolean;
  released?: PrintTemplate | null;
};
export type Choice = { key: string; name: string; version: number; preferred: boolean };
export type ReportOutput = { query: ReportQuery; version: number };
export type PrintTarget = {
  key: string;
  version: number;
  purpose: 'BILL' | 'REPORT';
  ids?: string[];
  report?: ReportOutput;
};

async function post<Response>(path: string, params: object, signal?: AbortSignal) {
  return (await request.post<Result<Response>>('/sys/development/' + path, params, { signal })).data
    .data;
}
export const printApi = {
  list: (application: string, signal: AbortSignal) =>
    post<PrintDesign[]>('app-workspace/printTemplates', { application }, signal),
  compare: async (application: string, key: string, signal: AbortSignal) => {
    const [current] = await post<PrintDesign[]>(
      'app-workspace/printTemplates',
      { application, key },
      signal,
    );
    if (!current || current.definition.key !== key) throw new Error('模板不存在，请刷新后重新核对');
    return current;
  },
  save: (draft: PrintDraft) => post<PrintDesign>('app-workspace/savePrintTemplate', draft),
  publish: (draft: PrintDesign) =>
    post<PrintDesign>('app-workspace/publishPrintTemplate', {
      key: draft.definition.key,
      version: draft.version,
    }),
  preview: async (draft: PrintDraft) =>
    (
      await request.post<Blob>('/sys/development/app-workspace/previewPrintTemplate', draft, {
        responseType: 'blob',
      })
    ).data,
  choices: ({ key, version, purpose }: PrintTarget, signal: AbortSignal) =>
    post<Choice[]>('bill-print/choices', { key, version, purpose }, signal),
  generate: (target: PrintTarget, template?: Choice) =>
    post<FileArtifactReference>('bill-print/generate', {
      ids: target.ids,
      template: template?.key,
      version: template?.version ?? 0,
      report: target.report,
      format: template ? 'PDF' : 'XLSX',
    }),
  download: async (id: string) =>
    (await request.post<Blob>('/sys/base/file-artifact/download', { id }, { responseType: 'blob' }))
      .data,
};
