import type { PageForm } from '@/types/api';

export type MottoPeriod = 'MORNING' | 'NOON' | 'AFTERNOON' | 'EVENING';

export interface MottoListForm extends PageForm {
  keyword?: string;
}

export interface MottoVO {
  id: string;
  version: number;
  period: MottoPeriod;
  content: string;
  createTime?: string;
  updateTime?: string;
}

export interface MottoSaveForm {
  id?: string;
  version?: number;
  period: MottoPeriod;
  content: string;
}
