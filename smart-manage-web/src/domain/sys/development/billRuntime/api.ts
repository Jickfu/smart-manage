import request from '@/api/request';
import type { ListPageQueryParams } from '@/domain/common/page/list/useListPageQuery';
import type { BillHistoryItem } from '@/domain/common/registry/domainExtensions';
import type { PageData, Result } from '@/types/api';
import type {
  BillDefinition,
  BillOption,
  BillRecord,
  BillRow,
  BillVersion,
  PublishedBill,
} from './types';

const path = '/sys/development/bill';
type Search = { pageNum: number; pageSize: number; keyword?: string };
export interface BillCommand extends BillVersion, BillRow {
  requestId?: string;
  expectedOrgId: string;
  bizDate: string;
  version?: number;
  entries: Record<string, BillRow[]>;
}
export interface BillApproval {
  definition: BillDefinition;
  record: BillRecord;
  publishedVersion: number;
}
export const billApi = {
  definition: (objectKey: string) =>
    request
      .post<Result<PublishedBill>>(`${path}/definition`, { objectKey })
      .then((response) => response.data.data),
  listPage: (published: BillVersion, params: ListPageQueryParams) =>
    request
      .post<Result<PageData<BillRecord>>>(`${path}/listPage`, { ...params, ...published })
      .then((response) => response.data.data),
  detail: (published: BillVersion, id: string) =>
    request
      .post<Result<BillRecord>>(`${path}/detail`, { ...published, id })
      .then((response) => response.data.data),
  save: (command: BillCommand) =>
    request.post<Result<string>>(`${path}/save`, command).then((response) => response.data.data),
  submit: (command: BillCommand) =>
    request.post<Result<string>>(`${path}/submit`, command).then((response) => response.data.data),
  workflowRounds: (objectKey: string, id: string) =>
    request
      .post<Result<BillHistoryItem[]>>(`${path}/workflow-rounds`, { objectKey, id })
      .then((response) => response.data.data),
  approval: (objectKey: string, id: string, instanceId: string, businessAuthorized: boolean) =>
    request
      .post<Result<BillApproval>>(
        `${path}/${businessAuthorized ? 'business-' : ''}approval-detail`,
        {
          objectKey,
          id,
          instanceId,
        },
      )
      .then((response) => response.data.data),
  delete: (published: BillVersion, { id, version }: BillRecord) =>
    request
      .post<Result<string>>(`${path}/delete`, { ...published, id, version })
      .then((response) => response.data.data),
  referenceOptions: (
    published: BillVersion,
    fieldId: string,
    params: Search & { scope?: 'LIST'; filterValue?: unknown; ids?: string[] },
  ) =>
    request
      .post<Result<PageData<BillOption>>>(`${path}/referenceOptions`, {
        ...published,
        fieldId,
        ...params,
      })
      .then((response) => response.data.data),
};
