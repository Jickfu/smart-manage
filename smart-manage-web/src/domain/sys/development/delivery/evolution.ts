/** 回填声明和单据定义分开存放，不进入运行时模型、业务记录或普通设计导出。 */
export type Fill = {
  fieldId: string;
  mode: 'FIXED' | 'CODE' | 'FIELD' | 'FORMULA';
  value?: string | null;
  sources?: string[] | null;
  digest?: string | null;
};

export const stepNames = {
  CREATE_TABLE: '创建实体表',
  CREATE_RELATION: '创建关系表',
  COMMENT: '更新说明',
  APPROVAL: '审批关联',
  ADD_COLUMN: '新增字段',
  RENAME_TABLE: '表名调整',
  RENAME_COLUMN: '列名调整',
  WIDEN: '扩容',
  REQUIRED: '保存必填',
  BACKFILL: '存量回填',
};

export type EvolutionStep = {
  sectionId: string;
  fieldId?: string | null;
  name: string;
  key: string;
  tableName: string;
  column?: string | null;
  kind: keyof typeof stepNames;
  before?: string | null;
  after?: string | null;
  description: string;
  affected: number;
  passed: number;
  samples: string[];
};

export type BillEvolution = {
  steps: EvolutionStep[];
  fills: Fill[];
  fingerprint: string;
  issues: string[];
  changes: string[];
};

export type PublicationRequest = {
  objectKey: string;
  version: number;
  fingerprint: string;
  requestId: string;
};
export type ReceiptRequest = Pick<PublicationRequest, 'objectKey' | 'requestId'>;
export type PublicationReceipt = ReceiptRequest & {
  previousVersion: number;
  publishedVersion: number;
  status: 'COMMITTED' | 'ROLLED_BACK' | 'REJECTED';
  message: string;
  evolution?: BillEvolution | null;
};

export function needsConfirmation(step: EvolutionStep) {
  return ['RENAME_TABLE', 'RENAME_COLUMN', 'REQUIRED', 'BACKFILL'].includes(step.kind);
}

export function backfillIssue(items: { evolution?: BillEvolution | null }[], allowed: boolean) {
  if (
    allowed ||
    !items.some((item) => item.evolution?.steps.some((step) => step.kind === 'BACKFILL'))
  )
    return;
  return '当前账号缺少存量数据处理权限，无法执行这批变更。';
}

/** 同一行可能涉及多个回填步骤。只显示各操作的步骤数，不能把行数误报为业务记录总数。 */
export function changeSummary(items: { evolution?: BillEvolution | null }[]) {
  const counts = new Map<string, number>();
  for (const item of items) {
    for (const step of item.evolution?.steps ?? []) {
      if (!needsConfirmation(step)) continue;
      const label = stepNames[step.kind];
      counts.set(label, (counts.get(label) ?? 0) + 1);
    }
  }
  return Array.from(counts, ([label, count]) => label + ' ' + count + ' 项').join('、');
}
