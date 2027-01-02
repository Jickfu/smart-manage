import {
  DATE_FORMAT,
  beijingNow,
  normalizeDateTimeText,
  parseBeijingTime,
} from '@/domain/common/component/beijingTime';
import type { ListFilterCondition, ListSortCondition } from '@/domain/common/page/list/listQuery';
import { columnKey, fromCondition, isNumeric, queryField, type ListSource } from './listModel';
import type { BillListColumn, BillListFilter, BillListView } from './listTypes';
import type { BillRecord, BillRow, BillValues } from './types';
import { scaled, fraction, plain } from '../formula/decimal';

export function listRowKey(record: BillRecord, detailKey?: string) {
  const detailId = detailKey && record.entries[detailKey]?.[0]?.id;
  return detailId ? record.id + ':' + detailId : record.id;
}

export function sourceRow(record: BillRecord, source: ListSource): BillRow | undefined {
  return source.entity.key === 'head' ? record : record.entries[source.entity.key]?.[0];
}

function raw(source: ListSource, row?: BillRow) {
  if (source.property) return row?.labels?.[source.field.key + '.' + source.property];
  return source.system
    ? (row as BillRecord)?.[source.field.key as 'number' | 'billStatus' | 'bizDate' | 'enabled']
    : row?.values[source.field.key];
}

type Value = BillValues[string] | undefined;

function compare(source: ListSource, left: Value, right: Value) {
  if (left == null || right == null) return left == null ? (right == null ? 0 : 1) : -1;
  const first = String(left),
    second = String(right);
  if (queryField(source).type === 'DATETIME') {
    const start = normalizeDateTimeText(first) ?? first;
    const end = normalizeDateTimeText(second) ?? second;
    return start === end ? 0 : start < end ? -1 : 1;
  }
  if (
    isNumeric(queryField(source)) &&
    [first, second].every((text) => /^-?\d+(\.\d+)?$/.test(text))
  ) {
    const scale = Math.max(fraction(first), fraction(second));
    const difference = scaled(first, scale) - scaled(second, scale);
    return difference === 0n ? 0 : difference < 0n ? -1 : 1;
  }
  return first.localeCompare(second, 'zh-CN');
}

function project(column: BillListColumn, source: ListSource, rows: BillRow[]) {
  // 多个属性共享原引用 ID，属性值从同一展示行的 labels 中读取。
  if (source.property) return rows[0]?.values[source.field.key] ?? null;
  const values = rows.map((row) => raw(source, row)).filter((value) => value != null);
  if (!values.length) return null;
  if (column.aggregate === 'SUM') {
    const numbers = values.map(String);
    if (!numbers.every((value) => /^-?\d+(\.\d+)?$/.test(value))) return null;
    const scale = Math.max(...numbers.map(fraction));
    const total = numbers.reduce((sum, value) => sum + scaled(value, scale), 0n);
    return plain(total, scale);
  }
  if (column.aggregate === 'MAX' || column.aggregate === 'MIN') {
    values.sort((left, right) => compare(source, left, right));
    return column.aggregate === 'MIN' ? values[0]! : values.at(-1)!;
  }
  return raw(source, rows[0]) ?? null;
}

function dateMatches(value: string, operator: string) {
  const now = beijingNow().startOf('day');
  const date = parseBeijingTime(value, DATE_FORMAT);
  switch (operator) {
    case 'TODAY':
      return now.isSame(date, 'day');
    case 'THIS_WEEK':
      return now.isSame(date, 'week');
    case 'THIS_MONTH':
      return now.isSame(date, 'month');
    case 'LAST_MONTH':
      return now.subtract(1, 'month').isSame(date, 'month');
    case 'PAST_MONTH':
    case 'PAST_THREE_MONTHS':
      return (
        !date.isAfter(now) &&
        !date.isBefore(now.subtract(operator === 'PAST_MONTH' ? 1 : 3, 'month'))
      );
    default:
      return false;
  }
}

function matches(source: ListSource, row: BillRow | undefined, item: BillListFilter) {
  const value = raw(source, row);
  // 引用未选择或样例未提供该属性时，不能把它算作已命中「为空」。
  if (source.property && (!row?.values[source.field.key] || value === undefined)) return false;
  const values = Array.isArray(value) ? value : value == null ? [] : [String(value)];
  if (item.operator === 'EMPTY') return !values.length || value === '';
  if (item.operator === 'NOT_EMPTY') return values.length > 0 && value !== '';
  if (value == null) return false;
  const target = item.values[0] ?? '';
  if (queryField(source).type === 'DATETIME') {
    const time = normalizeDateTimeText(String(value));
    if (!time) return false;
    // 查询精度为秒，代码对象返回的毫秒或微秒仍属于所选结束秒。
    const second = time.slice(0, 19);
    const begin = normalizeDateTimeText(target) ?? target;
    if (item.operator === 'EQ') return second.slice(0, begin.length) === begin;
    if (item.operator === 'BETWEEN') {
      const last = item.values[1] ?? '';
      const end = normalizeDateTimeText(last) ?? last;
      return second >= begin && second.slice(0, end.length) <= end;
    }
    return dateMatches(time.slice(0, 10), item.operator);
  }
  const order = compare(source, value, target);
  switch (item.operator) {
    case 'IN':
      return item.values.some((entry) => values.includes(entry));
    case 'ALL':
      return item.values.every((entry) => values.includes(entry));
    case 'EQ':
      return order === 0;
    case 'NE':
      return order !== 0;
    case 'GT':
      return order > 0;
    case 'GE':
      return order >= 0;
    case 'LT':
      return order < 0;
    case 'LE':
      return order <= 0;
    case 'CONTAINS':
      return String(value).includes(target);
    case 'NOT_CONTAINS':
      return !String(value).includes(target);
    case 'STARTS_WITH':
      return String(value).startsWith(target);
    case 'ENDS_WITH':
      return String(value).endsWith(target);
    case 'BETWEEN':
      return order >= 0 && compare(source, value, item.values[1]) <= 0;
    default:
      return dateMatches(String(value), item.operator);
  }
}

/** 沙箱只处理传入的测试单。展开、汇总及行条件与运行查询使用相同口径，不向业务接口发请求。 */
export function previewRows(
  record: BillRecord,
  view: BillListView,
  sources: Map<string, ListSource>,
  detailKey: string | undefined,
  keyword: string,
  filters: ListFilterCondition[],
  sort?: ListSortCondition,
) {
  const conditions = [...view.fixedFilters, ...filters.map(fromCondition)];
  const grouped = new Map<string, BillListFilter[]>();
  const columnConditions: BillListFilter[] = [];
  for (const item of conditions) {
    if (item.path.startsWith('col:')) {
      columnConditions.push(item);
      continue;
    }
    const source = sources.get(item.path);
    if (!source) continue;
    const key = source.entity.key;
    grouped.set(key, [...(grouped.get(key) ?? []), item]);
  }
  // 与展开查询的左连接一致，空单只展示单头，不虚构可命中明细条件的行。
  const samples =
    detailKey && record.entries[detailKey]?.length
      ? record.entries[detailKey].map((row, index) => ({
          ...record,
          entries: { ...record.entries, [detailKey]: [{ ...row, id: row.id ?? String(index) }] },
        }))
      : [record];
  const selected = samples.flatMap((sample) => {
    const rows = (source: ListSource) =>
      source.entity.key === 'head' ? [sample] : (sample.entries[source.entity.key] ?? []);
    if (
      keyword.trim() &&
      !view.quick.some((path) => {
        const source = sources.get(path);
        return (
          source &&
          rows(source).some((row) =>
            matches(source, row, {
              path,
              operator: view.match ?? 'CONTAINS',
              values: [keyword.trim()],
            }),
          )
        );
      })
    )
      return [];
    for (const [key, items] of grouped) {
      const candidates = key === 'head' ? [sample] : (sample.entries[key] ?? []);
      const test = (row: BillRow, item: BillListFilter) =>
        matches(sources.get(item.path)!, row, item);
      if (
        view.separateRows
          ? !items.every((item) => candidates.some((row) => test(row, item)))
          : !candidates.some((row) => items.every((item) => test(row, item)))
      )
        return [];
    }
    const entries: BillRecord['entries'] = {};
    if (detailKey) entries[detailKey] = sample.entries[detailKey] ?? [];
    for (const column of view.columns) {
      const source = sources.get(column.path);
      if (!source || source.entity.key === 'head' || source.entity.key === detailKey) continue;
      const list = rows(source);
      const [row] = (entries[source.entity.key] ??= [{ values: {}, labels: list[0]?.labels }]);
      row!.values[source.field.key] = project(column, source, list);
    }
    const projected = { ...sample, entries };
    for (const condition of columnConditions) {
      const column = view.columns.find((item) => columnKey(item) === condition.path);
      const source = column && sources.get(column.path);
      if (source && !matches(source, sourceRow(projected, source), condition)) return [];
    }
    return [projected];
  });
  const column = view.columns.find((item) =>
    sort ? columnKey(item) === sort.field : item.id === view.sortId,
  );
  const source = column && sources.get(column.path);
  if (source)
    selected.sort((left, right) => {
      const first = raw(source, sourceRow(left, source)),
        second = raw(source, sourceRow(right, source));
      const descending =
        (sort?.order ?? view.sortOrder) === 'DESC' && first != null && second != null;
      return compare(source, first, second) * (descending ? -1 : 1);
    });
  return selected;
}
