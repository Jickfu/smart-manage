import request from '@/api/request';
import type { Result } from '@/types/api';

// 服务端 Long 同样可能以十进制文本返回。
type Count = number | string;

export interface InvocationOverview {
  todayTotal: Count;
  todaySuccess: Count;
  hours: Array<{ startTime: string; total: Count; failed: Count }>;
  operations: Array<{ key: string; total: Count }>;
  applications: Array<{ key: string; total: Count }>;
  failures: Array<{
    id: string;
    requestTime: string;
    operationKey?: string;
    applicationNumber?: string;
    resultType: string;
  }>;
}

export const openApiHomeApi = {
  applications: () =>
    request
      .get<Result<{ enabled: Count }>>('/sys/openapi/home/applications')
      .then((response) => response.data.data),
  catalog: () =>
    request
      .get<Result<{ published: Count }>>('/sys/openapi/home/catalog')
      .then((response) => response.data.data),
  invocations: () =>
    request
      .get<Result<InvocationOverview>>('/sys/openapi/home/invocations')
      .then((response) => response.data.data),
};
