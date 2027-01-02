import { scaled } from '../../formula/decimal';
import type { PushQuantity, QuantityEntry, QuantityRow } from './types';

export type Quantities = ReadonlyMap<string, ReadonlyMap<string, string>>;

/** 仅移除末尾小数零，输入、剩余量和提交参数全程按十进制文本处理。 */
export function normalizeQuantity(text: string) {
  return text.includes('.') ? text.replace(/0+$/, '').replace(/\.$/, '') : text;
}

export function hasRemaining(row: QuantityRow) {
  return !row.remaining.startsWith('-') && /[1-9]/.test(row.remaining);
}

export function quantityIssue(entry: QuantityEntry, row: QuantityRow, text: string) {
  const value = normalizeQuantity(text);
  if (!/^(0|[1-9]\d*)(\.\d+)?$/.test(value) || value === '0') return '本次数量须大于零';
  const [whole = '', fraction] = value.split('.');
  if ((fraction?.length ?? 0) > entry.scale) return '本次数量最多保留 ' + entry.scale + ' 位小数';
  if (whole !== '0' && whole.length > entry.precision - entry.scale)
    return '本次数量超出目标字段范围，请调小数量';
  if (scaled(value, entry.scale) > scaled(row.remaining, entry.scale))
    return '本次数量不能超过剩余量';
}

export function selectedQuantities(entries: QuantityEntry[], selection: Quantities) {
  const rows: PushQuantity[] = [];
  for (const entry of entries) {
    const selected = selection.get(entry.sourceEntryId);
    if (!selected) continue;
    // 提交顺序以服务器返回的源行顺序为准，和勾选先后、前端分页无关。
    for (const row of entry.rows) {
      const text = selected.get(row.id);
      if (text === undefined) continue;
      const reason = quantityIssue(entry, row, text);
      if (reason)
        return { rows, error: entry.sourceEntryName + '第 ' + row.position + ' 行，' + reason };
      rows.push({
        sourceEntryId: entry.sourceEntryId,
        sourceRowId: row.id,
        quantity: normalizeQuantity(text),
      });
    }
  }
  return { rows, error: undefined };
}
