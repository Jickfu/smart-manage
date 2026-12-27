import request from '@/api/request';
import type { Result } from '@/types/api';

interface ApplicationSummary {
  saved: number | string;
  submitted: number | string;
}

export function getApplicationSummary(kind: 'leave' | 'travel') {
  return request
    .post<Result<ApplicationSummary>>(`/demo/office/${kind}/home-summary`)
    .then((response) => response.data.data);
}
