import { generateUUID } from '@/utils';
import { isEnum, isMultiple, referenceProperties } from '../billRuntime/billValues';
import { fieldTypes } from '../billRuntime/fieldTypes';
import { propertyType } from './referenceModel';
import {
  canFilterColumn,
  canSort,
  columnKey,
  isNumeric,
  labelOf,
  queryable,
  queryField,
  type ListSource,
} from '../billRuntime/listModel';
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

/** 展示属性列无需升级格式，编辑器与保存入口按启用的查询能力选择定义格式。 */
export function usesPropertyFilters(definition: BillDefinition) {
  const view = definition.listView;
  if (!view) return false;
  return (
    [...view.quick, ...view.common, ...view.advanced].some((path) => path.includes('.')) ||
    [...view.fixedFilters, ...view.defaultFilters].some(({ path }) => path.includes('.')) ||
    view.columns.some((column) => column.filterable && column.path.includes('.'))
  );
}

/** 选择前提示和实际写入共用资格判定。 */
export function listFieldIssue(view: BillListView, source: ListSource, region: ListRegion) {
  const { path } = source;
  if (region === 'table') return;
  if (!queryable(source)) return '多选引用属性仅供展示，查询请选择引用字段';
  if (region === 'quick') {
    if (queryField(source).type !== 'TEXT') return '快捷搜索支持编码及文本字段';
    return;
  }
  const other = region === 'common' ? 'advanced' : 'common';
  if (view[other].includes(path)) return '该字段已加入' + regions[other] + '，可先移除再添加';
}

export function addListField(
  view: BillListView,
  source: ListSource,
  region: ListRegion,
  before?: string,
) {
  const issue = listFieldIssue(view, source, region);
  if (issue) return issue;
  const { path, field } = source;
  if (region === 'table') {
    const existing = view.columns.find((item) => item.path === path);
    if (existing) return { selected: columnKey(existing) };
    if (view.columns.length >= 150) return '列表最多可配置150列';
    const column = {
      id: generateUUID(),
      path,
      sortable: canSort(field),
      filterable: canFilterColumn(source),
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
  const selected = region + ':' + path;
  const items = view[region];
  if (items.includes(path)) return { selected };
  if (items.length >= 100) return '每个查询区最多可配置100项';
  const next = { ...view, [region]: [...items, path] };
  return { selected, next };
}

/** 整组校验通过后只交给设计器一次变更，超限时不保留前几项。 */
export function addListFields(view: BillListView, sources: ListSource[], region: ListRegion) {
  let next = view;
  let selected = '';
  for (const source of sources) {
    const result = addListField(next, source, region);
    if (typeof result === 'string') return result;
    if (result.next) {
      next = result.next;
      selected = result.selected;
    }
  }
  return selected ? { selected, next } : '请勾选要添加的字段';
}

export function regionPosition(view: BillListView, selected: string) {
  const region = regionOf(selected);
  if (region === 'table') {
    return {
      index: view.columns.findIndex((column) => columnKey(column) === selected),
      count: view.columns.length,
    };
  }
  return {
    index: view[region].findIndex((path) => region + ':' + path === selected),
    count: view[region].length,
  };
}

/** 大纲仅支持同一区域内的相对移动。方向为零是删除命令，拖回原位必须忽略。 */
export function reorderRegion(
  view: BillListView,
  selected: string,
  anchor: string,
  before: boolean,
) {
  if (regionOf(selected) !== regionOf(anchor)) return;
  const from = regionPosition(view, selected).index;
  const to = regionPosition(view, anchor).index;
  if (from < 0 || to < 0 || from === to) return;
  const offset = to - from + (before ? 0 : 1) - (from < to ? 1 : 0);
  if (offset) return changeRegion(view, selected, offset);
}

export function changeRegion(view: BillListView, selected: string, direction: number) {
  const region = regionOf(selected);
  const { index, count } = regionPosition(view, selected);
  const canMove = index >= 0 && index + direction >= 0 && index + direction < count;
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
  if (isNumeric(source.field) || source.field.type === 'DATE' || source.field.type === 'DATETIME')
    options.push({ label: '最小值', value: 'MIN' }, { label: '最大值', value: 'MAX' });
  return options;
}

export function columnFormats({ field, property }: ListSource): Record<string, string> | undefined {
  if (isNumeric(field)) return { number: '千分位' };
  if (field.type === 'DATE') return { date: '年/月/日' };
  if (!property && (isEnum(field) || isMultiple(field))) return { tags: '标签' };
}
