import { beijingNow } from '@/domain/common/component/beijingTime';
import { formatBudget, maxSegments } from '../../base/numberRule/numberFormat';
import type { NumberResetPeriod, NumberRuleSegment } from '../../base/numberRule/types';

/** 不传编号设置时，单据继续使用 ID，资料继续使用手工编码。 */
export type BillNumbering =
  | { source: 'LOCAL' }
  | {
      source: 'MANAGED';
      scopeType: 'GLOBAL' | 'ORG';
      resetPeriod: NumberResetPeriod;
      startValue: number;
      segments: NumberRuleSegment[];
    };

/** 仅给设计器展示格式，示例日期和变量不参与服务端正式取号。 */
export function numberingExample(numbering: BillNumbering | null | undefined): string {
  if (!numbering) return '';
  if (numbering.source === 'LOCAL') return '由本地规则生成';
  const { segments, startValue } = numbering;
  const { variableCount, available } = formatBudget(segments, startValue);
  const organization = 'ORG'.slice(
    0,
    variableCount ? Math.max(0, Math.floor(available / variableCount)) : 3,
  );
  const today = beijingNow();
  return segments
    .map((segment) => {
      let value: string;
      switch (segment.segmentType) {
        case 'VARIABLE':
          value = organization;
          break;
        case 'DATE':
          value = segment.format ? today.format(segment.format.toUpperCase()) : '';
          break;
        case 'SEQUENCE':
          value = String(startValue).padStart(segment.length ?? 1, '0');
          break;
        default:
          value = segment.value?.trim() ?? '';
      }
      return value + (segment.separator ?? '');
    })
    .join('');
}

/** 导入包在进入字段编辑器前检查类型，正式发布仍由服务端按引用和实际组织核验。 */
export function readableNumbering(value: unknown, global = false): boolean {
  if (value == null) return true;
  if (typeof value !== 'object' || Array.isArray(value)) return false;
  if ('source' in value && value.source === 'LOCAL') {
    return Object.entries(value).every(([key, item]) => key === 'source' || item == null);
  }
  const { source, scopeType, resetPeriod, startValue, segments } = value as Partial<
    Extract<BillNumbering, { source: 'MANAGED' }>
  >;
  return (
    source === 'MANAGED' &&
    (scopeType === 'GLOBAL' || (!global && scopeType === 'ORG')) &&
    !!resetPeriod &&
    ['NEVER', 'YEAR', 'MONTH', 'DAY'].includes(resetPeriod) &&
    typeof startValue === 'number' &&
    Number.isInteger(startValue) &&
    startValue >= 1 &&
    startValue <= 2147483647 &&
    Array.isArray(segments) &&
    segments.length > 0 &&
    segments.length <= maxSegments &&
    segments.every(
      (segment, index) =>
        segment?.sort === index + 1 &&
        ['DATE', 'SEQUENCE', 'FIXED', 'VARIABLE'].includes(segment.segmentType) &&
        (segment.value == null || typeof segment.value === 'string') &&
        (segment.separator == null || typeof segment.separator === 'string') &&
        (segment.format == null || ['yyyy', 'yyyyMM', 'yyyyMMdd'].includes(segment.format)) &&
        (segment.length == null ||
          (Number.isInteger(segment.length) && segment.length >= 1 && segment.length <= 18)),
    )
  );
}
