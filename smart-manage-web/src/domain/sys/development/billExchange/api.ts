import request from '@/api/request';
import type { Result } from '@/types/api';
import type { FileArtifactReference } from '@/domain/common/fileArtifactApi';
import type { DataExportLayout } from '@/domain/common/dataExchange/DataExchangeActions';
import type {
  ExchangeCatalog,
  ExchangeRevision,
  ExchangeTemplate,
  ExportRequest,
  ImportRequest,
  ImportResult,
} from './types';

const path = '/sys/development/bill/exchange';

/** 初始化固定使用默认模板，仅上传归属和版本。普通导入由用户在模板中选择字段。 */
export function uploadExchangeFile(
  url: string,
  { file, requestId, options }: ImportRequest,
  application?: string,
) {
  const data = new FormData();
  data.append('requestId', requestId);
  data.append('file', file);
  if (application !== undefined) {
    data.append('application', application);
    data.append('objectKey', options.objectKey);
    data.append('publishedVersion', String(options.publishedVersion));
    data.append('expectedOrgId', options.expectedOrgId);
  } else data.append('options', JSON.stringify(options));
  return request
    .post<Result<ImportResult>>(url, data, { timeout: 120_000 })
    .then((response) => response.data.data);
}

export const billExchangeApi = {
  columns: (revision: ExchangeRevision, layout: DataExportLayout, signal?: AbortSignal) =>
    request
      .post<Result<ExchangeCatalog>>(path + '/columns', { ...revision, layout }, { signal })
      .then((response) => response.data.data),
  template: (form: ExchangeTemplate) =>
    request
      .post<Blob>(path + '/template', form, { responseType: 'blob' })
      .then((response) => response.data),
  export: (form: ExportRequest) =>
    request
      .post<
        Result<FileArtifactReference & { warning?: string }>
      >(path + '/export', form, { timeout: 120_000 })
      .then((response) => response.data.data),
  check: (form: ImportRequest) => uploadExchangeFile(path + '/check', form),
  import: (form: ImportRequest) => uploadExchangeFile(path + '/import', form),
  result: (form: ExchangeRevision & { requestId: string }) =>
    request
      .post<Result<ImportResult>>(path + '/result', form)
      .then((response) => response.data.data),
};
