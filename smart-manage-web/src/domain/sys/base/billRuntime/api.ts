import request from '@/api/request';
import type { ListPageQueryParams } from '@/domain/common/page/list/useListPageQuery';
import type { PageData, Result } from '@/types/api';
import type { BillRecord, BillRow, BillVersion, PublishedBill } from './types';

type Search = { pageNum: number; pageSize: number; keyword?: string };
export interface BillCommand extends BillVersion, BillRow {
  expectedOrgId: string;
  bizDate: string;
  version?: number;
  entries: Record<string, BillRow[]>;
}
export const billApi = {
  definition: (objectKey: string) =>
    request
      .post<Result<PublishedBill>>('/sys/base/bill/definition', { objectKey })
      .then((response) => response.data.data),
  listPage: (published: BillVersion, params: ListPageQueryParams) =>
    request
      .post<Result<PageData<BillRecord>>>('/sys/base/bill/listPage', { ...params, ...published })
      .then((response) => response.data.data),
  detail: (published: BillVersion, id: string) =>
    request
      .post<Result<BillRecord>>('/sys/base/bill/detail', { ...published, id })
      .then((response) => response.data.data),
  save: (command: BillCommand) =>
    request
      .post<Result<string>>('/sys/base/bill/save', command)
      .then((response) => response.data.data),
  submit: (command: BillCommand) =>
    request
      .post<Result<string>>('/sys/base/bill/submit', command)
      .then((response) => response.data.data),
  delete: (published: BillVersion, { id, version }: BillRecord) =>
    request
      .post<Result<string>>('/sys/base/bill/delete', { ...published, id, version })
      .then((response) => response.data.data),
  referenceOptions: (
    published: BillVersion,
    fieldId: string,
    params: Search & { scope?: 'LIST'; filterValue?: unknown; ids?: string[] },
  ) =>
    request
      .post<
        Result<PageData<{ id: string; number: string; name: string }>>
      >('/sys/base/bill/referenceOptions', { ...published, fieldId, ...params })
      .then((response) => response.data.data),
};
