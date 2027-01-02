import request from '@/api/request';
import type { Result } from '@/types/api';
import type {
  BillEvolution,
  PublicationRequest,
  PublicationReceipt,
  ReceiptRequest,
} from '../delivery/evolution';
import type {
  DesignHistory,
  HistoryPreview,
  HistoryTarget,
  RestoreRequest,
} from './versions/types';
import type {
  BillDesignSummary,
  BillDesignDetail,
  DesignCatalog,
  Draft,
  Revision,
  FieldAccess,
  SaveFieldAccess,
} from './types';

const path = '/sys/development/bill-design';
function post<Data>(operation: string, form: unknown, signal?: AbortSignal) {
  return request
    .post<Result<Data>>(path + '/' + operation, form, { signal })
    .then((response) => response.data.data);
}

export const billDesignApi = {
  history: (objectKey: string, signal: AbortSignal) =>
    post<DesignHistory>('history', { objectKey }, signal),
  historyPreview: (target: HistoryTarget, signal: AbortSignal) =>
    post<HistoryPreview>('historyPreview', target, signal),
  historyCandidate: (request: RestoreRequest) =>
    post<BillDesignDetail>('historyCandidate', request),
  restoreHistory: (request: RestoreRequest) => post<BillDesignDetail>('restoreHistory', request),
  evolution: (revision: Revision) => post<BillEvolution>('evolution', revision),
  receipt: (request: ReceiptRequest, signal?: AbortSignal) =>
    post<PublicationReceipt | null>('receipt', request, signal),
  receipts: (objectKey: string, signal: AbortSignal) =>
    post<PublicationReceipt[]>('receipts', { objectKey }, signal),
  fieldAccess: (objectKey: string, signal?: AbortSignal) =>
    post<FieldAccess>('fieldAccess', { objectKey }, signal),
  saveFieldAccess: (command: SaveFieldAccess) => post<FieldAccess>('saveFieldAccess', command),
  list: (signal?: AbortSignal) => post<BillDesignSummary[]>('list', {}, signal),
  catalog: (signal?: AbortSignal) => post<DesignCatalog>('catalog', {}, signal),
  detail: (objectKey: string, signal?: AbortSignal) =>
    post<BillDesignDetail>('detail', { objectKey }, signal),
  save: ({ version, definition, workspaceGroupId, fills }: Draft) =>
    post<BillDesignDetail>('save', {
      version,
      definition,
      workspaceGroupId,
      fills,
      supportedSchemaVersion: 11,
    }),
  publish: (revision: PublicationRequest) => post<BillDesignDetail>('publish', revision),
};
