import request from '@/api/request';
import type { Result } from '@/types/api';
import type { BillOption } from '../billRuntime/types';
import type {
  Issue,
  ListQuery,
  PluginSpec,
  Rule,
  RuleDetail,
  RuleFilePreview,
  RulePage,
  RuleSave,
  Simulation,
  SimulationRequest,
  SourceItem,
  SourceQuery,
} from './types';

function post<Response>(operation: string, params: object, signal?: AbortSignal) {
  return request
    .post<Result<Response>>('/sys/development/bill-conversion/' + operation, params, { signal })
    .then((response) => response.data.data);
}

export const billConversionApi = {
  constantPage: (
    params: {
      objectKey: string;
      version: number;
      scope: string;
      fieldId: string;
      expectedOrgId: string;
      pageNum: number;
      pageSize: number;
      keyword?: string;
      ids?: string[];
    },
    signal?: AbortSignal,
  ) => post<{ total: number; records: BillOption[] }>('constantPage', params, signal),
  listPage: (params: ListQuery) =>
    post<RulePage>('listPage', params).then((page) => ({
      ...page,
      pageNum: params.pageNum,
      pageSize: params.pageSize,
    })),
  detail: (id: string, signal: AbortSignal) => post<RuleDetail>('detail', { id }, signal),
  save: (params: RuleSave) => post<RuleDetail>('save', params),
  publish: (params: { id: string; version: number }) => post<RuleDetail>('publish', params),
  // 原文提交给严格的转换规则解析器，不能先用 JSON.parse 丢弃重复属性。
  validateFile: (content: string) =>
    request
      .post<Result<RuleFilePreview>>('/sys/development/bill-conversion/validateFile', content, {
        headers: { 'Content-Type': 'application/json' },
      })
      .then((response) => response.data.data),
  validate: (rule: Rule) => post<Issue[]>('validate', { rule }),
  catalog: (signal: AbortSignal) => post<PluginSpec[]>('catalog', {}, signal),
  sourcePage: (params: SourceQuery) =>
    post<{ total: number; records: SourceItem[] }>('sourcePage', params),
  simulate: (params: SimulationRequest, signal: AbortSignal) =>
    post<Simulation>('simulate', params, signal),
};
