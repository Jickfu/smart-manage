import type { PageNoticeConfig } from '@/domain/common/component/PageNotice';
import { missingClientHandler } from '../billRuntime/clientHandler';

export const scenarios = {
  CONFIG: '应用配置',
  READ: '只读查询',
  CREATE: '新增保存',
  SUBMIT: '申请提交',
  PUSH: '申请及审批下推',
  MANUAL: '手工下推',
  COMMAND: '自定义操作',
  EDIT: '草稿补录',
  DELETE: '删除草稿',
  BILL_PRINT: '单据打印',
  REPORT: '报表查询',
  DRILL: '明细钻取',
  REPORT_PRINT: '报表打印',
  REPORT_EXPORT: '报表导出',
  HOME: '首页卡片',
} as const;
export type Scenario = keyof typeof scenarios;
export interface ReadinessRequest {
  application: string;
  objectKey?: string;
  scenario: Scenario;
  taskKey?: string;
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
  path?: string;
  binding?: string;
  version?: number;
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
    | 'RULE'
    | 'PRINT'
    | 'STORAGE'
    | 'NONE'
    | 'HOME'
    | 'FIELD';
}
export interface ReadinessTask {
  scenario: 'MANUAL' | 'COMMAND' | 'BILL_PRINT' | 'REPORT_PRINT';
  source: string;
  key: string;
  name: string;
  version: number;
}
export interface ReadinessResult {
  forecast: boolean;
  subject?: string;
  checkedAt?: string;
  tasks?: ReadinessTask[];
  clients?: { source: string; key: string; id: string; event: string; version: number }[];
  objects: { key: string; name: string; designId: string }[];
  reports: { key: string; name: string; designId: string }[];
  items: ReadinessItem[];
}

/** 服务端只确认插件注册。当前浏览器加载的前端代码单独核对，不执行插件。 */
export function withClientChecks(result: ReadinessResult): ReadinessResult {
  if (!result.clients?.length) return result;
  const checks = result.clients.map<ReadinessItem>((client) => {
    const missing = missingClientHandler(client.key, client.event);
    return {
      name: result.objects.find((entry) => entry.key === client.source)?.name ?? '业务对象',
      code: client.source,
      check: '当前前端',
      status: missing ? 'BLOCK' : 'PASS',
      path: client.event + ' / ' + client.id,
      reason: client.key + (missing ? ' 未部署，请核对当前前端版本' : ' 已登记，实际交互仍需试办'),
      location: 'DESIGN',
      binding: client.id,
      version: client.version,
    };
  });
  return { ...result, items: [...result.items, ...checks] };
}

export function reportScenario(value: string) {
  return ['REPORT', 'DRILL', 'HOME', 'REPORT_PRINT', 'REPORT_EXPORT'].includes(value);
}

/** 权限修复后结论和处理入口可能变化，复检仍按原对象和配置路径定位。 */
export function readinessRows(items: ReadinessItem[]) {
  const duplicates = new Map<string, number>();
  return items.map((item) => {
    const stable = JSON.stringify([item.code, item.check, item.path, item.binding]);
    const index = duplicates.get(stable) ?? 0;
    duplicates.set(stable, index + 1);
    return { ...item, rowKey: stable + index };
  });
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
      result.checkedAt && '只读检查 ' + result.checkedAt.replace('T', ' ').slice(0, 19),
      homeNotice,
    ]
      .filter(Boolean)
      .join('　'),
  };
}
