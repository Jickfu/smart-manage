import type { PageForm } from '@/types/api';

export interface OperateLogListForm extends PageForm {
  keyword?: string;
  success?: boolean;
  traceId?: string;
  beginTime?: string;
  endTime?: string;
}

export interface OperateLogListVO {
  id: string;
  bizName?: string;
  success: boolean;
  requestMethod?: string;
  requestUri?: string;
  ip?: string;
  durationMs?: string;
  username?: string;
  traceId?: string;
  createTime: string;
}

export interface OperateLogDetailVO extends OperateLogListVO {
  errorMsg?: string;
  className?: string;
  methodName?: string;
  userAgent?: string;
  requestParams?: string;
  responseBody?: string;
  userId?: string;
}
