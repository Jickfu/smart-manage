import { StandardBillStatus, standardBillStatusCatalog } from '@/domain/common/bill/billStatus';
import type {
  ListColumnFeatures,
  ListColumnFilterConfig,
  ListFilterCondition,
} from '@/domain/common/page/list/listQuery';
import { isMultiple, isReference, referenceProperties } from './billValues';
import type { BillDefinition, BillEntity, BillField } from './types';
import type { BillListColumn, BillListFilter, BillListView } from './listTypes';

export interface ListSource {
  path: string;
  name: string;
  entity: BillEntity;
  field: BillField;
  system?: boolean;
  property?: string;
  /** 真实引用字段负责回显和权限，单选属性按本身的数据类型查询。 */
  propertyField?: BillField;
}

/** 设计单据仅在启用审批时可以进入已审核状态，列表与业务对象引用共用该范围。 */
export function billStatusOptions(workflowEnabled = false) {
  return standardBillStatusCatalog.options.filter(
    ({ value }) =>
      value === StandardBillStatus.SAVED ||
      value === StandardBillStatus.SUBMITTED ||
      (workflowEnabled && value === StandardBillStatus.AUDITED),
  );
}

const billSystemFields: BillField[] = [
  { id: 'sys:number', key: 'number', name: '编码', type: 'TEXT' },
  { id: 'sys:bizDate', key: 'bizDate', name: '业务日期', type: 'DATE' },
  {
    id: 'sys:billStatus',
    key: 'billStatus',
    name: '单据状态',
    type: 'ENUM',
  },
];

const masterSystemFields: BillField[] = [
  billSystemFields[0]!,
  { id: 'sys:enabled', key: 'enabled', name: '使用状态', type: 'BOOLEAN' },
];
const parentField: BillField = {
  id: 'sys:parentId',
  key: 'parentId',
  name: '上级',
  type: 'REFERENCE',
};

export function systemFields(definition: BillDefinition) {
  if (!definition.masterData) return billSystemFields;
  return definition.masterData.structure === 'TREE'
    ? [...masterSystemFields, parentField]
    : masterSystemFields;
}

/** 完整候选集取自实体，未上屏字段和未加入当前列表的字段都有独立的选择资格。 */
export function listSources(definition: BillDefinition) {
  const sources = new Map<string, ListSource>();
  for (const entity of definition.entities) {
    if (entity.key === 'head')
      for (const item of definition.masterData ? masterSystemFields : billSystemFields) {
        const field =
          item.key === 'billStatus'
            ? { ...item, options: billStatusOptions(definition.workflowEnabled) }
            : item;
        sources.set(field.id, { path: field.id, name: field.name, entity, field, system: true });
      }
    for (const field of entity.fields) {
      if (field.access === 'HIDDEN') continue;
      const name = entity.key === 'head' ? field.name : entity.name + ' · ' + field.name;
      sources.set(field.id, { path: field.id, name, entity, field });
      for (const { id, name: label, type } of referenceProperties(field)) {
        if (id === 'id') continue;
        const path = field.id + '.' + id;
        sources.set(path, {
          path,
          entity,
          field,
          property: id,
          propertyField: { id: path, key: id, name: label, type: type as BillField['type'] },
          name: name + (id === 'number' || id === 'name' ? '' : ' · ') + label,
        });
      }
    }
  }
  return sources;
}

/** 选择视图按公开顺序独立投影，不继承维护列表的列、查询条件、详情链接和操作。 */
export function lookupView(definition: BillDefinition): BillDefinition {
  const fields = definition.entities[0]!.fields;
  const name = fields.find((field) => field.key === 'name');
  const columns = (definition.masterData?.lookupFields ?? []).map((path) => ({
    id: path,
    path,
    width: 160,
  }));
  return {
    ...definition,
    operations: [],
    listView: {
      columns: [
        { id: 'sys:number', path: 'sys:number', width: 160 },
        ...(name ? [{ id: name.id, path: name.id, title: '名称' }] : []),
        ...columns,
      ],
      quick: name ? ['sys:number', name.id] : ['sys:number'],
      common: [],
      advanced: [],
      fixedFilters: [],
      defaultFilters: [],
    },
  };
}

export function listViewOf(definition: BillDefinition): BillListView {
  if (!definition.listView && definition.masterData) {
    const name = definition.entities[0]?.fields.find((field) => field.key === 'name');
    // 未定制时列标识与服务端默认查询一致，仅编码和使用状态开放表头排序、筛选。
    return {
      columns: [
        {
          id: 'number',
          path: 'sys:number',
          link: true,
          width: 180,
          sortable: true,
          filterable: true,
        },
        ...definition.listFields.map((path) => ({
          id: 'field-' + path,
          path,
          width: path === name?.id ? undefined : 160,
        })),
        { id: 'enabled', path: 'sys:enabled', width: 110, sortable: true, filterable: true },
      ],
      quick: name ? ['sys:number', name.id] : ['sys:number'],
      match: 'CONTAINS',
      common: [],
      advanced: [],
      fixedFilters: [],
      defaultFilters: [],
    };
  }
  return (
    definition.listView ?? {
      columns: [
        {
          id: 'number',
          path: 'sys:number',
          link: true,
          width: definition.listFields.length ? 210 : undefined,
          sortable: true,
          filterable: true,
        },
        { id: 'bizDate', path: 'sys:bizDate', width: 130, sortable: true, filterable: true },
        { id: 'billStatus', path: 'sys:billStatus', width: 110, sortable: true, filterable: true },
        ...definition.listFields.map((path, index) => ({
          id: 'field-' + path,
          path,
          width: index === 0 ? undefined : 160,
        })),
      ],
      quick: ['sys:number'],
      match: 'CONTAINS',
      common: [],
      advanced: [],
      fixedFilters: [],
      defaultFilters: [],
    }
  );
}

export function listUsesField(definition: BillDefinition, fieldId: string) {
  const view = listViewOf(definition);
  return (
    view.detailId === fieldId ||
    [
      ...view.columns.map((column) => column.path),
      ...view.quick,
      ...view.common,
      ...view.advanced,
      ...view.fixedFilters.map((item) => item.path),
      ...view.defaultFilters.map((item) => item.path),
    ].some((path) => path.split('.')[0] === fieldId)
  );
}

export function withListView(definition: BillDefinition, listView: BillListView): BillDefinition {
  const head = new Set(definition.entities[0]?.fields.map((field) => field.id));
  return {
    ...definition,
    listView,
    listFields: listView.columns.map((column) => column.path).filter((path) => head.has(path)),
  };
}

export const isNumeric = (field: BillField) => field.type === 'DECIMAL' || field.type === 'INTEGER';
export const queryField = (source: ListSource) => source.propertyField ?? source.field;
export const queryable = (source: ListSource) => !source.property || !isMultiple(source.field);
export const canFilterColumn = (source: ListSource) =>
  queryable(source) && !isReference(queryField(source)) && source.propertyField?.type !== 'ENUM';
export const columnKey = (column: BillListColumn) => 'col:' + column.id;
export const canSort = (field: BillField) => !isReference(field) && !isMultiple(field);
export const grouped = (source: ListSource, view: BillListView) =>
  source.entity.key !== 'head' && source.entity.id !== view.detailId;
export const labelOf = (column: BillListColumn, source: ListSource) =>
  column.title?.trim() || source.name;

export function columnFilter(field: BillField): ListColumnFilterConfig {
  if (isNumeric(field)) return { type: 'number' };
  if (field.type === 'BOOLEAN') return { type: 'boolean' };
  if (field.type === 'DATE') return { type: 'date' };
  if (field.type === 'DATETIME') return { type: 'datetime' };
  if (isReference(field) || field.type === 'ENUM' || field.type === 'MULTI_ENUM')
    return { type: 'enum', options: field.options?.map(({ label, value }) => ({ label, value })) };
  return { type: 'string' };
}

export function listFeatures(view: BillListView, sources: Map<string, ListSource>) {
  const features: ListColumnFeatures = {};
  for (const column of view.columns) {
    const source = sources.get(column.path);
    if (source)
      features[columnKey(column)] = {
        label: labelOf(column, source),
        sorter: Boolean(column.sortable),
        filter: column.filterable ? columnFilter(queryField(source)) : undefined,
      };
  }
  for (const path of [...view.common, ...view.advanced]) {
    const source = sources.get(path);
    if (!source) continue;
    features[path] = { label: source.name, filter: columnFilter(queryField(source)) };
    if (isMultiple(source.field))
      features['all:' + path] = {
        label: source.name + '（全部）',
        filter: columnFilter(source.field),
      };
  }
  return features;
}

const noValue = [
  'EMPTY',
  'NOT_EMPTY',
  'TODAY',
  'THIS_WEEK',
  'THIS_MONTH',
  'LAST_MONTH',
  'PAST_MONTH',
  'PAST_THREE_MONTHS',
];
export function filterCount(operator: string) {
  if (noValue.includes(operator)) return 0;
  if (operator === 'BETWEEN') return 2;
  return 1;
}

export function ready(item: BillListFilter) {
  return (
    item.values.length >= filterCount(item.operator) &&
    item.values.every((value) => value.trim() !== '')
  );
}

export function toCondition(filter: BillListFilter, source: ListSource): ListFilterCondition {
  const { operator, values, path } = filter;
  const type = columnFilter(queryField(source)).type;
  const all = operator === 'ALL';
  const condition: ListFilterCondition = {
    field: all ? 'all:' + path : path,
    type,
    operator: (all ? 'IN' : operator) as ListFilterCondition['operator'],
  };
  if (['IN', 'ALL', 'BETWEEN'].includes(operator))
    condition.values = type === 'boolean' ? values.map((value) => value === 'true') : values;
  else if (filterCount(operator)) condition.value = values[0];
  return condition;
}

export function fromCondition(condition: ListFilterCondition): BillListFilter {
  const all = condition.field.startsWith('all:');
  return {
    path: all ? condition.field.slice(4) : condition.field,
    operator: all ? 'ALL' : condition.operator,
    values:
      condition.values?.map(String) ?? (condition.value == null ? [] : [String(condition.value)]),
  };
}

export function initialConditions(view: BillListView, sources: Map<string, ListSource>) {
  return view.defaultFilters.flatMap((item) => {
    const source = sources.get(item.path);
    return source && item.values.length >= filterCount(item.operator)
      ? [toCondition(item, source)]
      : [];
  });
}

function object(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

/** 导入前只校验可安全编辑的结构。路径、汇总方法等业务约束发布时由服务端再核验。 */
export function readableListView(value: unknown, definition: BillDefinition): boolean {
  if (value == null) return true;
  if (!object(value) || !Array.isArray(value.columns) || value.columns.length > 150) return false;
  const sources = listSources(definition);
  const path = (input: unknown): input is string => typeof input === 'string' && sources.has(input);
  const keys = new Set<string>();
  const paths = new Set<string>();
  for (const column of value.columns) {
    if (
      !object(column) ||
      typeof column.id !== 'string' ||
      !/^[A-Za-z0-9_-]{1,90}$/.test(column.id) ||
      keys.has(column.id) ||
      !path(column.path) ||
      paths.has(column.path)
    )
      return false;
    keys.add(column.id);
    paths.add(column.path);
    if (
      (column.width != null && !Number.isInteger(column.width)) ||
      ['title', 'fixed', 'align', 'format', 'aggregate'].some(
        (key) => column[key] != null && typeof column[key] !== 'string',
      ) ||
      ['hidden', 'link', 'sortable', 'filterable'].some(
        (key) => column[key] != null && typeof column[key] !== 'boolean',
      )
    )
      return false;
  }
  for (const fields of [value.quick, value.common, value.advanced]) {
    if (
      !Array.isArray(fields) ||
      fields.length > 100 ||
      !fields.every(path) ||
      fields.length !== new Set(fields).size
    )
      return false;
  }
  for (const filters of [value.fixedFilters, value.defaultFilters]) {
    if (
      !Array.isArray(filters) ||
      filters.length > 20 ||
      !filters.every(
        (filter) =>
          object(filter) &&
          path(filter.path) &&
          typeof filter.operator === 'string' &&
          Array.isArray(filter.values) &&
          filter.values.every((item) => typeof item === 'string'),
      )
    )
      return false;
  }
  return (
    ['detailId', 'sortId', 'sortOrder', 'match'].every(
      (key) => value[key] == null || typeof value[key] === 'string',
    ) &&
    (value.separateRows == null || typeof value.separateRows === 'boolean')
  );
}
