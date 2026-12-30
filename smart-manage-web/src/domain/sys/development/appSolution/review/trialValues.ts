import type { Review } from './types';

// 候选可暂存未完成的输入。明细校验和试算摘要使用同一份解析规则，不能把无效数据视为空表。
export function readDetailRows(text: string): Record<string, string>[] | null {
  try {
    const rows: unknown = JSON.parse(text);
    if (
      Array.isArray(rows) &&
      rows.every(
        (row) =>
          row &&
          typeof row === 'object' &&
          !Array.isArray(row) &&
          Object.values(row).every((value) => typeof value === 'string'),
      )
    )
      return rows;
  } catch {
    return null;
  }
  return null;
}

export function trialValues(review: Review, index: number) {
  const sample = review.settings.samples[index - 1];
  if (!sample) return '—';
  const flow = review.flows.find((item) => item.business === sample.business);
  if (!flow) return '—';
  const values: string[] = [];
  if (sample.applicantId)
    values.push('申请人 ' + (review.applicantNames[sample.applicantId] ?? sample.applicantId));
  for (const [key, value] of Object.entries(sample.variables)) {
    if (Object.hasOwn(flow.collections, key)) {
      const rows = readDetailRows(value);
      const label = flow.detailLabels[key] ?? key;
      if (!rows) values.push(label + '格式无效');
      else if (rows.length) {
        // 明细最多上千行，只摘要展示前三行，完整内容始终保留在匹配试算中。
        const preview = rows.slice(0, 3).map((row) =>
          Object.entries(row)
            .map(([field, text]) => (flow.detailLabels[key + '.' + field] ?? field) + ' ' + text)
            .join('、'),
        );
        values.push(
          label + '（' + rows.length + ' 行）' + preview.join(' / ') + (rows.length > 3 ? '…' : ''),
        );
      }
    } else if (value && Object.hasOwn(flow.fields, key)) {
      values.push((flow.conditionLabels[key] ?? key) + ' ' + value);
    }
  }
  return values.join('、') || '—';
}
