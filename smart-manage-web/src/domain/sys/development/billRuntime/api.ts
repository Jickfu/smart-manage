import request from '@/api/request';
import type { BusinessAttachmentFormValues } from '@/domain/common/attachment/types';
import type { ListPageQueryParams } from '@/domain/common/page/list/useListPageQuery';
import type { BillHistoryItem } from '@/domain/common/registry/domainExtensions';
import type { PageData, Result } from '@/types/api';
import type {
  BillActionResult,
  BillButtonCommand,
  BillDefinition,
  BillOption,
  BillRecord,
  BillRow,
  BillVersion,
  MasterDataTree,
  ReferenceTreeSource,
  TreeRange,
  PublishedBill,
} from './types';

const path = '/sys/development/bill';
type Search = { pageNum: number; pageSize: number; keyword?: string };
export interface BillCommand extends BillVersion, BillRow, Partial<BusinessAttachmentFormValues> {
  requestId?: string;
  expectedOrgId: string;
  bizDate?: string;
  number?: string;
  parentId?: string | null;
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
  listPage: (published: BillVersion, params: ListPageQueryParams & TreeRange) =>
    request
      .post<Result<PageData<BillRecord>>>(`${path}/listPage`, { ...params, ...published })
      .then((response) => response.data.data),
  detail: (published: BillVersion, id: string) =>
    request
      .post<Result<BillRecord>>(`${path}/detail`, { ...published, id })
      .then((response) => response.data.data),
  previewAction: async (
    published: BillVersion & { expectedOrgId: string },
    records: BillRecord[],
    command: BillButtonCommand,
  ) => {
    if (records.length === 1) {
      const { id, version } = records[0]!;
      const response = await request.post<Result<BillActionResult>>(path + '/previewAction', {
        ...published,
        id,
        version,
        command: command.id,
      });
      return [response.data.data];
    }
    const response = await request.post<Result<BillActionResult[]>>(path + '/previewBatch', {
      ...published,
      command: command.id,
      batchMode: command.batchMode,
      records: records.map(({ id, version }) => ({ id, version })),
    });
    return response.data.data;
  },
  executeBatch: async (
    published: BillVersion & { expectedOrgId: string },
    records: BillRecord[],
    command: BillButtonCommand,
  ) => {
    const response = await request.post<Result<{ records: BillActionResult[] }>>(
      path + '/executeBatch',
      {
        ...published,
        command: command.id,
        batchMode: command.batchMode,
        records: records.map(({ id, version }) => ({ id, version })),
      },
    );
    return response.data.data.records;
  },
  execute: (
    published: BillVersion & { expectedOrgId: string },
    { id, version }: BillRecord,
    command: string,
  ) =>
    request
      .post<Result<string>>(`${path}/execute`, { ...published, id, version, command })
      .then((response) => response.data.data),
  save: (command: BillCommand) =>
    request.post<Result<string>>(`${path}/save`, command).then((response) => response.data.data),
  setEnabled: (
    published: BillVersion & { expectedOrgId: string },
    { id, version }: BillRecord,
    enabled: boolean,
  ) =>
    request
      .post<Result<string>>(`${path}/${enabled ? 'enable' : 'disable'}`, {
        ...published,
        id,
        version,
      })
      .then((response) => response.data.data),
  tree: (
    { objectKey, publishedVersion }: BillVersion,
    source?: ReferenceTreeSource,
    signal?: AbortSignal,
  ) =>
    request
      .post<
        Result<MasterDataTree>
      >(`${path}/tree`, { objectKey, publishedVersion, ...source }, { signal })
      .then((response) => response.data.data),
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
    params: Search & TreeRange & { scope?: 'LIST'; filterValue?: unknown; ids?: string[] },
  ) =>
    request
      .post<Result<PageData<BillOption>>>(`${path}/referenceOptions`, {
        ...published,
        fieldId,
        ...params,
      })
      .then((response) => response.data.data),
};
