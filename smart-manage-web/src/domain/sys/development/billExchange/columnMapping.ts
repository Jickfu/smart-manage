import type { ColumnOption, ExchangeColumn } from './types';

export interface ColumnDraft extends ColumnOption {
  selected: boolean;
  heading: string;
}

/** 模板只对本次交换生效。再次编辑时按已选列的顺序恢复，同时保留其余可选项。 */
export function copyColumns(columns: ColumnOption[], mapping?: ExchangeColumn[]): ColumnDraft[] {
  const positions = new Map(mapping?.map(({ key, title }, index) => [key, { title, index }]));
  return columns
    .slice()
    .sort(
      (first, second) =>
        (positions.get(first.key)?.index ?? columns.length) -
        (positions.get(second.key)?.index ?? columns.length),
    )
    .map((column) => {
      const option = positions.get(column.key);
      return {
        ...column,
        selected: !mapping || !!option || column.required,
        heading: option?.title ?? column.title,
      };
    });
}

export function validateColumns(draft: ColumnDraft[]) {
  const columns: ExchangeColumn[] = [];
  const invalid = new Set<string>();
  const titles = new Map<string, string>();
  for (const item of draft) {
    if (!item.selected) continue;
    const title = item.heading.trim();
    const duplicate = titles.get(title);
    if (!title || title.length > 80 || duplicate || /\p{Cc}/u.test(title)) invalid.add(item.key);
    if (duplicate) invalid.add(duplicate);
    titles.set(title, item.key);
    columns.push({ key: item.key, title });
  }
  return { columns, invalid };
}

export function moveColumn(rows: ColumnDraft[], index: number, offset: number): ColumnDraft[] {
  const next = index + offset;
  if (next < 0 || next >= rows.length) return rows;
  const copy = rows.slice();
  copy.splice(next, 0, ...copy.splice(index, 1));
  return copy;
}
