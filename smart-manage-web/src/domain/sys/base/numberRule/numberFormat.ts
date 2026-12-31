import type { EditField } from '@/domain/common/page/edit/EditPage';
import { basicDataReferenceKey } from './types';
import type { NumberReference, NumberRuleSegment, NumberResetPeriod } from './types';

export const maxSegments = 20;

const resetOptions = [
  { label: '不重置', value: 'NEVER' },
  { label: '每年', value: 'YEAR' },
  { label: '每月', value: 'MONTH' },
  { label: '每天', value: 'DAY' },
];

export const counterFields: EditField[] = [
  {
    label: '重置周期',
    dataIndex: 'resetPeriod',
    type: 'select',
    options: resetOptions,
    rules: [{ required: true, message: '请选择重置周期' }],
  },
  {
    label: '起始流水值',
    dataIndex: 'startValue',
    type: 'number',
    min: 1,
    max: 2147483647,
    precision: 0,
    tooltip: '仅新分段使用此起始值。调整起始值不会重置已有流水。',
    rules: [
      {
        required: true,
        type: 'integer',
        min: 1,
        max: 2147483647,
        message: '起始流水值应为1至2147483647之间的整数',
      },
    ],
  },
];

export function normalizeSegments(segments: NumberRuleSegment[]): NumberRuleSegment[] {
  // 类型切换后，隐藏的旧值既不参加试算，也不写入规则。
  return segments.map(({ segmentType, value, length, format, separator }, index) => ({
    sort: index + 1,
    segmentType,
    value: segmentType === 'SEQUENCE' ? undefined : value?.trim(),
    format: segmentType === 'DATE' ? format : undefined,
    length: segmentType === 'SEQUENCE' ? length : undefined,
    separator: separator ?? '',
  }));
}

const periodLengths = { NEVER: 0, YEAR: 4, MONTH: 6, DAY: 8 };

// 首号长度按流水起始值实际位数计算。业务变量使用真实编码，示例值不代表可用长度。
export function formatBudget(segments: NumberRuleSegment[], startValue: number) {
  let used = 0;
  let variableCount = 0;
  for (const segment of segments) {
    used += segment.separator?.length ?? 0;
    switch (segment.segmentType) {
      case 'FIXED':
        used += segment.value?.trim().length ?? 0;
        break;
      case 'DATE':
        used += segment.format?.length ?? 0;
        break;
      case 'SEQUENCE':
        used += Math.max(segment.length ?? 1, String(startValue ?? 1).length);
        break;
      case 'VARIABLE':
        variableCount++;
        break;
    }
  }
  return { used, variableCount, available: 64 - used };
}

export function formatError(
  segments: NumberRuleSegment[],
  reference: Pick<NumberReference, 'referenceKey' | 'variables'> | undefined,
  resetPeriod: NumberResetPeriod,
  startValue: number,
) {
  if (!segments?.length) return '请至少添加一个编号格式段';
  if (segments.length > maxSegments) return '编号格式段不能超过20段';
  if (segments.filter((segment) => segment.segmentType === 'SEQUENCE').length !== 1)
    return '编号格式必须且只能包含一个顺序号段';
  if (/\s$/.test(segments.at(-1)?.separator ?? '')) return '最后一段的分隔符不能以空白结尾';
  const { available, variableCount } = formatBudget(segments, startValue);
  if (available < variableCount) return '起始编号超过64个字符，请调整格式段或起始值';
  if (!reference) return;
  if (
    reference.referenceKey === basicDataReferenceKey &&
    segments.some(
      (segment) =>
        segment.separator?.includes('/') ||
        (segment.segmentType === 'FIXED' && segment.value?.includes('/')),
    )
  )
    return '基础资料编号不能包含路径分隔符 /';
  if (
    segments.some(
      (segment) =>
        (segment.segmentType === 'VARIABLE' || segment.segmentType === 'DATE') &&
        segment.value &&
        !reference.variables.some(
          (variable) =>
            variable.segmentType === segment.segmentType && variable.key === segment.value,
        ),
    )
  )
    return '当前编号引用不支持所选变量，请重新选择值或来源';
  const precision = periodLengths[resetPeriod];
  if (!precision) return;
  const businessDate = reference.variables.some(
    (variable) => variable.segmentType === 'DATE' && variable.key !== 'system.date',
  );
  const covered = segments.some(
    (segment) =>
      segment.segmentType === 'DATE' &&
      Boolean(segment.value) &&
      (segment.value !== 'system.date') === businessDate &&
      (segment.format?.length ?? 0) >= precision,
  );
  if (!covered)
    return `当前重置周期要求包含${businessDate ? '业务日期' : '系统日期'}，至少精确到 ${'yyyyMMdd'.slice(0, precision)}`;
}
