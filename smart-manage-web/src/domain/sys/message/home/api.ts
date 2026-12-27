import request from '@/api/request';
import type { Result } from '@/types/api';

export interface EmailTrend {
  date: string;
  accepted: number;
  failed: number;
  unknown: number;
}

interface EmailSummary {
  today: string;
  pending: number;
  retryWait: number;
  oldestWaitSeconds: number;
  trends: EmailTrend[];
}

interface BroadcastSummary {
  today: string;
  pending: number;
  failed: number;
  published: number;
}

export const messageHomeApi = {
  email: () =>
    request
      .get<Result<EmailSummary>>('/sys/message/home/email')
      .then((response) => response.data.data),
  broadcast: () =>
    request
      .get<Result<BroadcastSummary>>('/sys/message/home/broadcast')
      .then((response) => response.data.data),
};
