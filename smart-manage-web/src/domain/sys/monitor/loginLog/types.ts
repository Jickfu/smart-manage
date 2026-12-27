import type { PageForm } from '@/types/api';

export type LoginEventType =
  | 'LOGIN_SUCCESS'
  | 'LOGIN_FAILURE'
  | 'PASSWORD_CHANGE_REQUIRED'
  | 'LOGOUT'
  | 'SESSION_KICKED'
  | 'SESSION_REPLACED'
  | 'ACCOUNT_DELETED'
  | 'ACCOUNT_DISABLED'
  | 'PASSWORD_RESET_TERMINATED'
  | 'TEMPORARY_LOGIN_GRANT_CREATED'
  | 'TEMPORARY_LOGIN_SUCCESS';

export const eventTypeLabels: Record<LoginEventType, string> = {
  LOGIN_SUCCESS: '登录成功',
  LOGIN_FAILURE: '登录失败',
  PASSWORD_CHANGE_REQUIRED: '要求修改密码',
  LOGOUT: '退出登录',
  SESSION_KICKED: '会话被踢下线',
  SESSION_REPLACED: '会话被顶替',
  ACCOUNT_DELETED: '账号删除',
  ACCOUNT_DISABLED: '账号禁用',
  PASSWORD_RESET_TERMINATED: '重置密码下线',
  TEMPORARY_LOGIN_GRANT_CREATED: '生成代登录凭证',
  TEMPORARY_LOGIN_SUCCESS: '代登录成功',
};

export interface LoginLogListForm extends PageForm {
  keyword?: string;
  success?: boolean;
  eventType?: LoginEventType;
  traceId?: string;
  beginTime?: string;
  endTime?: string;
}

export interface LoginLogListVO {
  id: string;
  username?: string;
  nickname?: string;
  eventType: LoginEventType;
  success: boolean;
  ip?: string;
  traceId?: string;
  createTime: string;
}

export interface LoginLogDetailVO extends LoginLogListVO {
  userId?: string;
  failReason?: string;
  issuerUserId?: string;
  grantId?: string;
  userAgent?: string;
  grantReason?: string;
  grantExpiresAt?: string;
}
