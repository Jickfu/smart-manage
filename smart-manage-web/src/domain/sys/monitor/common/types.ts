import type { Dayjs } from 'dayjs';

export type AuditLogTimeRange = [Dayjs, Dayjs] | null;

export interface AuditLogTimeParams {
  beginTime?: string;
  startTime?: string;
  endTime?: string;
}
