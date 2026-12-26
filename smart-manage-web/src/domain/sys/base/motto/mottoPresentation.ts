import type { MottoPeriod } from './types';

/** 拒绝只有空白、格式符或组合标记的空行，同时保留表情中的零宽连接符。 */
export function normalizeMottoContent(value?: string | null) {
  const content = value?.trim() ?? '';
  return /[^\s\p{Cf}\p{M}]/u.test(content) ? content : '';
}

export const periodLabels: Record<MottoPeriod, string> = {
  MORNING: '上午',
  NOON: '中午',
  AFTERNOON: '下午',
  EVENING: '晚上',
};

export const periodOptions = Object.entries(periodLabels).map(([value, label]) => ({
  value,
  label,
}));
