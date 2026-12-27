export interface EmailAccount {
  id: string;
  number: string;
  name: string;
  host: string;
  port: number;
  securityMode: 'NONE' | 'STARTTLS' | 'SSL_TLS';
  username: string;
  passwordConfigured: boolean;
  fromAddress: string;
  fromName?: string;
  replyTo?: string;
  enabled: boolean;
  defaultAccount: boolean;
  allowManual: boolean;
  connectionTimeoutMs: number;
  readTimeoutMs: number;
  description?: string;
  version: number;
}
export interface AccountForm extends Omit<EmailAccount, 'id' | 'passwordConfigured' | 'enabled'> {
  id?: string;
  password?: string;
}
export interface AccountOption {
  id: string;
  number: string;
  name: string;
  defaultAccount: boolean;
  fromAddress: string;
}
export const emailStatusLabels: Record<string, string> = {
  PENDING: '待发送',
  SENDING: '发送中',
  SUCCESS: 'SMTP 已接受',
  RETRY_WAIT: '等待重试',
  FAILED: '失败',
  UNKNOWN: '结果未知',
  CANCELLED: '已取消',
};

export interface EmailRecord {
  id: string;
  sourceTaskId?: string;
  sceneKey: string;
  nextAttemptTime?: string;
  accountId: string;
  accountNumber: string;
  fromAddress: string;
  fromName?: string;
  to: string[];
  cc?: string[];
  bcc?: string[];
  subject: string;
  htmlBody?: string;
  textBody?: string;
  sensitiveContent: boolean;
  status: string;
  attemptCount: number;
  maxAttempts: number;
  errorCategory?: string;
  errorMessage?: string;
  createTime: string;
  completedTime?: string;
  version: number;
  attempts?: Array<Record<string, unknown>>;
}
export interface PageData<T> {
  pageNum: number;
  pageSize: number;
  total: number;
  records: T[];
}
