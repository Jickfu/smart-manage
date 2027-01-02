import { validCode } from '@/domain/common/registry/publishedIdentity';
import type {
  HomeDesign,
  HomeLayout,
  ReportCatalog,
  ReportColumn,
  ReportDefinition,
  ReportDesign,
  ReportField,
  ReportSource,
} from '../../report/types';

export type Draft =
  | ({ kind: 'REPORT' } & Omit<ReportDesign, 'id'> & { id?: string })
  | ({ kind: 'HOME' } & HomeDesign);

export const cardLimit = 16;

export function numericFields(fields: ReportColumn[]) {
  return fields.filter(
    (field): field is ReportField => field.type === 'DECIMAL' || field.type === 'INTEGER',
  );
}

export function emptyReport(application: string, source?: ReportSource): Draft {
  return {
    kind: 'REPORT',
    version: 0,
    publishedVersion: 0,
    changed: false,
    definition: {
      reportKey: application + '.',
      name: '',
      objectKey: source?.objectKey ?? '',
      sourceVersion: source?.version ?? 0,
      grouping: 'STATUS',
      period: 'MONTH',
      statuses: [],
    },
  };
}

export function bindValue(model: ReportDefinition, field?: ReportField): ReportDefinition {
  return {
    ...model,
    fieldId: field?.id,
    fieldType: field?.type,
    scale: field?.scale,
    unit: undefined,
  };
}

/** 换版只继承仍匹配的稳定字段标识和精度。换单时从头选择状态及指标。 */
export function bindSource(model: ReportDefinition, source: ReportSource): ReportDefinition {
  const next = { ...model, objectKey: source.objectKey, sourceVersion: source.version };
  if (model.objectKey !== source.objectKey)
    return bindValue({ ...next, statuses: [], lines: undefined });
  return next;
}

export function dependencyIssue(model: ReportDefinition, source?: ReportSource) {
  if (!source) return '请选择本应用已发布的设计单据';
  if (model.sourceVersion !== source.version) return '来源单据已换版，请核对后更新绑定';
  if (!source.workflow && model.statuses.includes('C'))
    return '来源单据未开启审批，请移除已审核状态';
  const lines = model.lines;
  if (source.code && !lines) return '代码单据需选择明细、执行进度或来源分配';
  if (lines) {
    const main = source.entries?.find((entry) => entry.id === lines.entryId);
    if (!main) return '请选择要查询的明细实体';
    const fields = [
      ...(source.entries?.find((entry) => !entry.id)?.fields ?? []),
      ...(source.entries?.find((entry) => entry.id && entry.id === main.parentEntryId)?.fields ??
        []),
      ...main.fields,
    ];
    if (
      !lines.columns.some((id) => main.fields.some((field) => field.id === id)) ||
      lines.columns.some((id) => !fields.some((field) => field.id === id))
    )
      return '请核对输出列，至少保留一个明细字段';
    if (
      lines.mode !== 'DETAIL' &&
      !source.rules?.some(
        (rule) =>
          rule.number === lines.ruleNumber &&
          rule.entryId === lines.measuredEntryId &&
          rule.fieldId === lines.measureFieldId,
      )
    )
      return '请选择适用的分次下推规则';
    if (lines.mode === 'PROGRESS') {
      const measured = source.entries?.find((entry) => entry.id === lines.measuredEntryId);
      const valid =
        measured?.id === main.id
          ? model.fieldId === lines.measureFieldId
          : measured?.parentEntryId === main.id &&
            measured.quantityFieldId === lines.measureFieldId &&
            measured.parentQuantityFieldId === model.fieldId;
      if (!model.fieldId || !valid) return '请选择原始数量与计划量对应的计量规则';
    }
    if (
      model.fieldId &&
      (!lines.columns.includes(model.fieldId) ||
        !main.fields.some(
          (field) =>
            field.id === model.fieldId &&
            field.type === model.fieldType &&
            field.scale === model.scale,
        ))
    )
      return '合计字段已失效或不在输出列中';
    return;
  }
  if (
    model.fieldId &&
    !source.fields.some(
      (field) =>
        field.id === model.fieldId && field.type === model.fieldType && field.scale === model.scale,
    )
  )
    return '合计字段已失效或精度发生变化，请重新选择';
}

export function reportIssue(model: ReportDefinition, catalog: ReportCatalog) {
  if (!validCode(model.reportKey.split('.')[2] ?? '') || model.reportKey.split('.').length !== 3)
    return '报表编码须以小写字母开头，限 30 位小写字母、数字和单下划线，不能使用保留名称或以下划线结尾';
  if (!model.name.trim() || model.name.trim().length > 60) return '请输入 1 至 60 个字符的报表名称';
  if (model.reportKey === model.objectKey) return '报表编码不能与来源单据相同';
  return dependencyIssue(
    model,
    catalog.sources.find((item) => item.objectKey === model.objectKey),
  );
}

export function homeIssue(model: HomeLayout, catalog: ReportCatalog) {
  if (model.cards.length > cardLimit) return '最多配置 16 张卡片';
  for (const [index, card] of model.cards.entries()) {
    const row = '第 ' + (index + 1) + ' 行，';
    const report = catalog.reports.find((item) => item.reportKey === card.reportKey);
    if (!report) return row + '请选择已发布报表';
    if (!card.title.trim() || card.title.trim().length > 60)
      return row + '请输入 1 至 60 个字符的卡片标题';
    if (card.kind === 'TOTAL' && !report.hasValue)
      return row + '该报表没有合计字段，请调整卡片类型';
  }
}
