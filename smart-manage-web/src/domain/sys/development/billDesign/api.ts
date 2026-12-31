import request from '@/api/request';
import type { Result } from '@/types/api';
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
export const billDesignApi = {
  fieldAccess: (objectKey: string, signal?: AbortSignal) =>
    request
      .post<Result<FieldAccess>>(`${path}/fieldAccess`, { objectKey }, { signal })
      .then((response) => response.data.data),
  saveFieldAccess: (command: SaveFieldAccess) =>
    request
      .post<Result<FieldAccess>>(`${path}/saveFieldAccess`, command)
      .then((response) => response.data.data),
  list: (signal?: AbortSignal) =>
    request
      .post<Result<BillDesignSummary[]>>(`${path}/list`, {}, { signal })
      .then((response) => response.data.data),
  catalog: (signal?: AbortSignal) =>
    request
      .post<Result<DesignCatalog>>(`${path}/catalog`, {}, { signal })
      .then((response) => response.data.data),
  detail: (objectKey: string, signal?: AbortSignal) =>
    request
      .post<Result<BillDesignDetail>>(`${path}/detail`, { objectKey }, { signal })
      .then((response) => response.data.data),
  save: ({ version, definition, workspaceGroupId }: Draft) =>
    request
      .post<Result<BillDesignDetail>>(`${path}/save`, { version, definition, workspaceGroupId })
      .then((response) => response.data.data),
  plan: (revision: Revision) =>
    request.post<Result<string[]>>(`${path}/plan`, revision).then((response) => response.data.data),
  publish: (revision: Revision) =>
    request
      .post<Result<BillDesignDetail>>(`${path}/publish`, revision)
      .then((response) => response.data.data),
};
