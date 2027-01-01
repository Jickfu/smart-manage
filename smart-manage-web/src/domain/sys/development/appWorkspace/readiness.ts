import type { PageNoticeConfig } from '@/domain/common/component/PageNotice';

export const scenarios = {
  CONFIG: '应用配置',
  READ: '只读查询',
  CREATE: '新增保存',
  SUBMIT: '申请提交',
  PUSH: '申请及审批下推',
  EDIT: '草稿补录',
  DELETE: '删除草稿',
  REPORT: '报表查询',
  DRILL: '明细钻取',
  HOME: '首页卡片',
} as const;
export type Scenario = keyof typeof scenarios;
export interface ReadinessRequest {
  application: string;
  objectKey?: string;
  scenario: Scenario;
  userId?: string;
  orgId?: string;
}

export const outcomes = {
  BLOCK: { label: '阻断', color: 'red' },
  REVIEW: { label: '待核对', color: 'orange' },
  PASS: { label: '通过', color: 'green' },
} as const;
export interface ReadinessItem {
  status: keyof typeof outcomes;
  check: string;
  name: string;
  code: string;
  reason: string;
  location:
    | 'APP'
    | 'USER'
    | 'MENU'
    | 'DESIGN'
    | 'RESOURCES'
    | 'NUMBER'
    | 'ROLE'
    | 'PLUGINS'
    | 'INITIALIZE'
    | 'REPORT'
    | 'HOME'
    | 'FIELD';
}
export interface ReadinessResult {
  forecast: boolean;
  subject?: string;
  objects: { key: string; name: string; designId: string }[];
  reports: { key: string; name: string; designId: string }[];
  items: ReadinessItem[];
}

export function summarize(result: ReadinessResult, homeNotice?: string): PageNoticeConfig {
  const counts = { BLOCK: 0, REVIEW: 0, PASS: 0 };
  for (const item of result.items) counts[item.status]++;
  const type = counts.REVIEW ? 'warning' : 'success';
  return {
    type: counts.BLOCK ? 'error' : type,
    key: 'readiness',
    title: [
      result.forecast ? '上线预测' : '检查结果',
      result.subject,
      '阻断 ' + counts.BLOCK + ' 项',
      '待核对 ' + counts.REVIEW + ' 项',
      '通过 ' + counts.PASS + ' 项',
      homeNotice,
    ]
      .filter(Boolean)
      .join('　'),
  };
}
