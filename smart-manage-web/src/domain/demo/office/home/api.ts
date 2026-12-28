import request from '@/api/request';
import type { Result } from '@/types/api';

interface LeaveSummary {
  saved: number | string;
  submitted: number | string;
}

export function getLeaveSummary() {
  return request
    .post<Result<LeaveSummary>>('/demo/office/leave/home-summary')
    .then((response) => response.data.data);
}
