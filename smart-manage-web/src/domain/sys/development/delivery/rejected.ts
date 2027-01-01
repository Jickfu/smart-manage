import { ApiError } from '@/api/ApiError';
import { isResourceUnavailable } from '@/api/queryErrorFeedback';

/** 明确的业务拒绝可以重新预检。网络中断、协议异常、网关或服务端故障均不能证明请求未提交。 */
export function isDeliveryRejected(error: unknown): error is ApiError {
  if (isResourceUnavailable(error)) return true;
  return (
    error instanceof ApiError &&
    error.source === 'API' &&
    (error.httpStatus ?? 200) < 500 &&
    error.apiCode != null &&
    error.apiCode >= 100400 &&
    error.apiCode < 100500
  );
}
