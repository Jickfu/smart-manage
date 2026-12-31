import { generateUUID } from '@/utils';
import { isEnum, isMultiple, isReference, referenceProperties } from '../billRuntime/billValues';
import { fieldTypes } from '../billRuntime/fieldTypes';
import { propertyType } from './referenceModel';
import { canSort, columnKey, isNumeric, labelOf, type ListSource } from '../billRuntime/listModel';
import type { BillListView } from '../billRuntime/listTypes';
import type { BillDefinition } from '../billRuntime/types';

export const regions = {
  table: '列表列',
  quick: '快捷搜索',
  common: '常用条件',
  advanced: '方案查询',
} as const;

export function listSourceType({ field, property }: ListSource) {
  if (!property) return fieldTypes[field.type];
  const item = referenceProperties(field).find((attribute) => attribute.id === property);
  return item ? (propertyType(item.type) ?? item.type) : '未知属性';
}
export type ListRegion = keyof typeof regions;
export function regionOf(key: string): ListRegion {
  if (key === 'quick' || key.startsWith('quick:')) return 'quick';
  if (key === 'common' || key.startsWith('common:')) return 'common';
  if (key === 'advanced' || key.startsWith('advanced:')) return 'advanced';
  return 'table';
}

export function addListField(
  view: BillListView,
  source: ListSource,
  region: ListRegion,
  before?: string,
) {
  const { path, field, property } = source;
  if (region === 'table') {
    const existing = view.columns.find((item) => item.path === path);
    if (existing) return { selected: columnKey(existing) };
    if (view.columns.length >= 150) return '列表最多可配置150列';
    const column = {
      id: generateUUID(),
      path,
      sortable: canSort(field),
      filterable: !isReference(field),
      link: path === 'sys:number',
      width: view.columns.some((item) => !item.hidden && !item.width && !item.fixed)
        ? 160
        : undefined,
    };
    const index = view.columns.findIndex((item) => item.id === before);
    const columns = view.columns.slice();
    columns.splice(index < 0 ? columns.length : index, 0, column);
    return { selected: columnKey(column), next: { ...view, columns } };
  }
  if (property) return '查询请使用引用字段本身，引用属性可添加到列表列';
  if (region === 'quick' && field.type !== 'TEXT') return '快捷搜索支持编码及文本字段';
  const selected = region + ':' + path;
  const items = view[region];
  if (items.includes(path)) return { selected };
  if (items.length >= 100) return '每个查询区最多可配置100项';
  const next = { ...view, [region]: [...items, path] };
  if (region !== 'quick') {
    const other = region === 'common' ? 'advanced' : 'common';
    if (view[other].includes(path)) return '该字段已加入' + regions[other] + '，可先移除再添加';
  }
  return { selected, next };
}

export function changeRegion(view: BillListView, selected: string, direction: number) {
  const region = regionOf(selected);
  const items =
    region === 'table'
      ? view.columns.map(columnKey)
      : view[region].map((path) => region + ':' + path);
  const index = items.indexOf(selected);
  const canMove = index >= 0 && index + direction >= 0 && index + direction < items.length;
  if (!canMove) return;
  const next = structuredClone(view);
  function update<Type>(values: Type[]) {
    const [current] = values.splice(index, 1);
    if (direction) values.splice(index + direction, 0, current!);
    return current!;
  }
  if (region === 'table') {
    const removed = update(next.columns);
    if (!direction && view.sortId === removed.id) {
      next.sortId = null;
      next.sortOrder = null;
    }
  } else {
    const path = update(next[region]);
    if (!direction && region !== 'quick')
      next.defaultFilters = next.defaultFilters.filter((item) => item.path !== path);
  }
  return next;
}

export function listOutline(
  definition: BillDefinition,
  view: BillListView,
  sources: Map<string, ListSource>,
) {
  const buttons = [
    { key: 'action:save', title: '新增' },
    { key: 'action:enable', title: '启用' },
    { key: 'action:disable', title: '停用' },
    { key: 'action:delete', title: '删除' },
    { key: 'action:refresh', title: '刷新' },
  ].filter(
    (item) => item.key === 'action:refresh' || definition.operations.includes(item.key.slice(7)),
  );
  const areas = (['quick', 'common', 'advanced'] as const).map((region) => ({
    key: region,
    title: regions[region],
    children: view[region].map((path) => ({
      key: region + ':' + path,
      title: sources.get(path)?.name ?? '字段已移除',
    })),
  }));
  const columns = view.columns.map((column) => {
    const source = sources.get(column.path);
    return {
      key: columnKey(column),
      title: (source ? labelOf(column, source) : '字段已移除') + (column.hidden ? '（隐藏）' : ''),
    };
  });
  return {
    key: 'list',
    title: definition.name + '列表',
    children: [
      { key: 'query', title: '查询区', children: areas },
      { key: 'toolbar', title: '操作栏', children: buttons },
      { key: 'table', title: '表格', children: columns },
    ],
  };
}
export interface OutlineNode {
  key: string;
  title: string;
  children?: OutlineNode[];
}
export function trail(root: OutlineNode, selected: string): OutlineNode[] {
  if (root.key === selected) return [root];
  for (const child of root.children ?? []) {
    const items = trail(child, selected);
    if (items.length) return [root, ...items];
  }
  return [];
}

export function aggregates(source: ListSource) {
  const options = [{ label: '首行', value: 'FIRST' }];
  if (isNumeric(source.field)) options.push({ label: '合计', value: 'SUM' });
  if (isNumeric(source.field) || source.field.type === 'DATE')
    options.push({ label: '最小值', value: 'MIN' }, { label: '最大值', value: 'MAX' });
  return options;
}

export function columnFormats({ field, property }: ListSource): Record<string, string> | undefined {
  if (isNumeric(field)) return { number: '千分位' };
  if (field.type === 'DATE') return { date: '年/月/日' };
  if (!property && (isEnum(field) || isMultiple(field))) return { tags: '标签' };
}
