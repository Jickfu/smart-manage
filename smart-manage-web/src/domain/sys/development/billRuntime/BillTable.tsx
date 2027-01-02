import { useState, type ComponentProps } from 'react';
import { Button, Space, Tag } from 'antd';
import type { PermissionAction } from '@/domain/common/page/access/access';
import { commandLabel } from './commandButtons';
import { commandsAt } from './commandModel';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import type { ColumnsType } from 'antd/es/table';
import ListPage from '@/domain/common/page/list/ListPage';
import ListFilterSummary from '@/domain/common/page/list/ListFilterSummary';
import { createFilterSummaryLabel } from '@/domain/common/page/list/useListColumnFeatures';
import type { ListFilterCondition, ListSortCondition } from '@/domain/common/page/list/listQuery';
import { PageTabTitleContext } from '@/domain/common/page/tab/pageTabTitleContext';
import { standardBillStatusCatalog } from '@/domain/common/bill/billStatus';
import { BillCommonFilters, BillFilterEditor } from './BillListFilters';
import { displayItem, displayValue, referencePropertyLabel } from './billValues';
import { useListReferenceLabels } from './useListReferenceLabels';
import {
  columnKey,
  fromCondition,
  initialConditions,
  isNumeric,
  labelOf,
  listFeatures,
  listSources,
  listViewOf,
  queryField,
  ready,
  toCondition,
  type ListSource,
} from './listModel';
import MasterTreePanel from './MasterTreePanel';
import { ALL_NODES, useTreeRange } from './masterTree';
import { lookupView } from './listModel';
import { listRowKey, previewRows, sourceRow } from './listPreview';
import type { BillDefinition, BillRecord, BillVersion } from './types';
import type { BillListColumn, BillListFilter } from './listTypes';

type TableSettings = Omit<ComponentProps<typeof ListPage<BillRecord>>, 'columns'>;
type DesignEvents = {
  selected: string;
  select: (key: string) => void;
  drop?: (path: string, at?: string) => void;
};
type BaseProps = {
  definition: BillDefinition;
  published?: BillVersion & { orgId: string };
  open?: (row: BillRecord) => void;
  rowActions?: (row: BillRecord) => PermissionAction[];
  design?: DesignEvents;
};
type PreviewProps = BaseProps & {
  lookup?: boolean;
  preview: BillRecord;
  onPreviewAction?: (action: 'save' | 'detail' | 'refresh') => void;
};
type BillTableProps = PreviewProps | (BaseProps & TableSettings);

function renderCell(column: BillListColumn, source: ListSource, record: BillRecord) {
  const row = sourceRow(record, source);
  if (!row) return '';
  const { field, property } = source;
  if (source.path === 'sys:enabled')
    return (
      <Tag color={record.enabled ? 'success' : 'default'}>{record.enabled ? '启用' : '停用'}</Tag>
    );
  if (source.path === 'sys:billStatus') {
    const status = record.billStatus && standardBillStatusCatalog.get(record.billStatus);
    return status ? <Tag color={status.color}>{status.label}</Tag> : record.billStatus;
  }
  if (property) {
    const values = row.values[field.key];
    if (Array.isArray(values))
      return values
        .map((id) =>
          referencePropertyLabel(
            field,
            property,
            row.labels?.[field.key + '.' + id + '.' + property],
          ),
        )
        .filter(Boolean)
        .join('、');
    return referencePropertyLabel(field, property, row.labels?.[field.key + '.' + property]);
  }
  const value = source.system
    ? record[field.key as 'bizDate' | 'number']
    : displayValue(field, row);
  if (!value) return '';
  if (column.format === 'number') {
    const [whole, part] = value.split('.');
    const integer = whole!.replace(/\B(?=(\d{3})+(?!\d))/g, ',');
    return part ? integer + '.' + part : integer;
  }
  if (column.format === 'date') return value.replaceAll('-', '/');
  if (column.format === 'tags') {
    const cell = row.values[field.key];
    const choices = Array.isArray(cell) ? cell : [String(cell)];
    return choices.map((choice) => <Tag key={choice}>{displayItem(field, row, choice)}</Tag>);
  }
  return value;
}

function CommandLinks({ actions }: { actions: PermissionAction[] }) {
  return (
    <Space size={0} wrap>
      {actions.map((action) => (
        <Button
          key={action.key}
          type="link"
          size="small"
          danger={action.danger}
          disabled={action.disabled}
          loading={action.loading}
          onClick={action.onClick}
        >
          {action.label}
        </Button>
      ))}
    </Space>
  );
}

function TableBody({
  definition,
  open,
  published,
  design,
  rowActions,
  ...settings
}: BaseProps & TableSettings) {
  const feedback = useOperationFeedback();
  const sources = listSources(definition);
  const view = listViewOf(definition);
  const features = listFeatures(view, sources);
  const selectSources = (paths: string[]) => paths.flatMap((path) => sources.get(path) ?? []);
  const defaults = (paths: string[]) =>
    view.defaultFilters.filter((item) => paths.includes(item.path));
  const [common, setCommon] = useState(() => defaults(view.common));
  const [advanced, setAdvanced] = useState(() => defaults(view.advanced));
  const [editor, setEditor] = useState(false);
  const filters = settings.columnFilters ?? [];
  const tableFilters = filters.filter((condition) => condition.field.startsWith('col:'));
  const headerFilters = tableFilters.map(fromCondition);
  const queryFilters = filters.filter((condition) => !condition.field.startsWith('col:'));
  function updateQuery(commonItems: BillListFilter[], advancedItems: BillListFilter[]) {
    const conditions = [...commonItems, ...advancedItems].filter(ready).flatMap((item) => {
      const source = sources.get(item.path);
      return source ? [toCondition(item, source)] : [];
    });
    if (conditions.length + tableFilters.length > 20) {
      feedback.warning('查询区与表头筛选合计最多20项');
      return false;
    }
    setCommon(commonItems);
    setAdvanced(advancedItems);
    settings.onColumnFiltersChange?.([...tableFilters, ...conditions]);
    return true;
  }
  const active = [...common, ...advanced].filter(ready);
  const referenceOptions = useListReferenceLabels(published, sources, active);
  const summary = active.flatMap((item, index) => {
    const source = sources.get(item.path);
    if (!source) return [];
    const condition = toCondition(item, source);
    const options = referenceOptions(item, source);
    const feature = features[condition.field];
    return [
      {
        key: String(index),
        label: createFilterSummaryLabel(
          condition,
          options && feature ? { ...feature, filter: { type: 'enum', options } } : feature,
        ),
        onRemove: () =>
          updateQuery(
            common.filter((other) => other !== item),
            advanced.filter((other) => other !== item),
          ),
      },
    ];
  });
  const columns: ColumnsType<BillRecord> = [];
  for (const column of view.columns) {
    const source = sources.get(column.path);
    if (!source) continue;
    const key = columnKey(column);
    columns.push({
      key,
      ellipsis: true,
      title: labelOf(column, source),
      hidden: !!column.hidden,
      width: column.width ?? undefined,
      fixed: column.fixed ?? undefined,
      // 取消用户排序时恢复发布定义。默认降序列需先切换到升序，避免点击后始终回到降序。
      sortDirections:
        view.sortId === column.id && view.sortOrder === 'DESC' ? ['descend', 'ascend'] : undefined,
      align: column.align ?? (isNumeric(queryField(source)) ? 'right' : undefined),
      onHeaderCell: design
        ? () => ({
            className: design.selected === key ? 'sm-bd-list-picked' : '',
            onClick: () => design.select(key),
            onDragOver: (event) => event.preventDefault(),
            onDrop: (event) => {
              event.preventDefault();
              event.stopPropagation();
              design.drop?.(event.dataTransfer.getData('text/plain'), column.id);
            },
          })
        : undefined,
      render: (_value, row) => {
        const content = renderCell(column, source, row);
        if (!column.link || !open) return content;
        // 允许将明细列设为唯一的详情入口，无分录时也要能打开单头补录。
        return (
          <Button type="link" size="small" onClick={() => open(row)}>
            {content || '查看详情'}
          </Button>
        );
      },
    });
  }
  if (rowActions)
    columns.push({
      key: 'actions',
      title: '操作',
      fixed: 'end',
      width: 180,
      render: (_text, row) => <CommandLinks actions={rowActions(row)} />,
    });
  return (
    <>
      <ListPage<BillRecord>
        {...settings}
        columns={columns}
        columnFeatures={features}
        columnFilters={tableFilters}
        columnSort={
          settings.columnSort ??
          (view.sortId && view.sortOrder
            ? { field: 'col:' + view.sortId, order: view.sortOrder }
            : undefined)
        }
        onColumnFiltersChange={(next) => {
          if (next.length + queryFilters.length > 20)
            feedback.warning('查询区与表头筛选合计最多20项');
          else settings.onColumnFiltersChange?.([...next, ...queryFilters]);
        }}
        onQuickSearch={view.quick.length ? settings.onQuickSearch : undefined}
        quickSearchPlaceholder={
          '搜索' +
          selectSources(view.quick)
            .map((source) => source.name)
            .join('、')
        }
        filterContent={
          view.common.length ? (
            <BillCommonFilters
              sources={selectSources(view.common)}
              outside={{ definition, filters: [...advanced, ...headerFilters] }}
              published={published}
              filters={common}
              onChange={(next) => updateQuery(next, advanced)}
            />
          ) : null
        }
        filterSummary={
          <>
            {settings.filterSummary}
            {summary.length > 0 && <ListFilterSummary items={summary} />}
          </>
        }
        toolbarExtra={
          <>
            {settings.toolbarExtra}
            {view.advanced.length ? (
              <Button
                className="sm-bill-advanced-trigger"
                onClick={() => (design ? design.select('advanced') : setEditor(true))}
              >
                方案查询
              </Button>
            ) : null}
          </>
        }
      />
      {editor && (
        <BillFilterEditor
          title="方案查询"
          outside={{ definition, filters: [...common, ...headerFilters] }}
          filters={advanced}
          defaultFilters={defaults(view.advanced)}
          sources={selectSources(view.advanced)}
          published={published}
          onChange={(next) => {
            if (updateQuery(common, next)) setEditor(false);
          }}
          onCancel={() => setEditor(false)}
        />
      )}
    </>
  );
}

/** 设计、预览也复用 ListPage。隔离页签标题、个人设置和真实业务命令。 */
function PreviewTable({ definition, preview, design, onPreviewAction, lookup }: PreviewProps) {
  const feedback = useOperationFeedback();
  const view = listViewOf(definition);
  const sources = listSources(definition);
  const detailKey = definition.entities.find((entity) => entity.id === view.detailId)?.key;
  const [keyword, setKeyword] = useState('');
  const [filters, setFilters] = useState<ListFilterCondition[]>(() =>
    initialConditions(view, sources),
  );
  const [sort, setSort] = useState<ListSortCondition>();
  const [page, setPage] = useState({ num: 1, size: 20 });
  const resetPage = () => setPage((previous) => ({ ...previous, num: 1 }));
  const structure = definition.masterData?.structure;
  const [node, setNode] = useState(ALL_NODES);
  const range = useTreeRange(structure);
  const hideRow = structure === 'TREE' && range.range(node).includeNode === false;
  const records = hideRow
    ? []
    : previewRows(preview, view, sources, detailKey, keyword, filters, sort);
  const current = Math.min(page.num, Math.max(1, Math.ceil(records.length / page.size)));
  const operation = (key: 'save' | 'delete' | 'refresh') => () => {
    if (design) design.select('action:' + key);
    else if (key === 'delete') feedback.warning('预览中不会删除测试单据');
    else onPreviewAction?.(key);
  };
  const previewCommands = (position: 'list' | 'row') =>
    lookup
      ? []
      : commandsAt(definition, position).map((command) => ({
          key: 'preview:' + command.id,
          label: commandLabel(command),
          onClick: () => feedback.info('预览中不会执行“' + command.name + '”'),
        }));
  const buttons = previewCommands('list');
  const links = previewCommands('row');
  const configured = commandsAt(definition, 'list');
  const masterDefaults = definition.masterData
    ? ['enable', 'disable']
        .filter((key) => !configured.some((command) => command.operation === key))
        .map((key) => ({
          key,
          label: key === 'enable' ? '启用' : '停用',
          disabled: !design,
          onClick: () => design?.select('action:' + key),
        }))
    : [];
  return (
    <PageTabTitleContext.Provider value={null}>
      <TableBody
        definition={definition}
        design={design}
        title={definition.name}
        rowKey={(row) => listRowKey(row, detailKey)}
        dataSource={records.slice((current - 1) * page.size, current * page.size)}
        treePanel={
          structure &&
          structure !== 'FLAT' && (
            <MasterTreePanel
              nodes={[
                {
                  id: 'preview',
                  name:
                    structure === 'TREE'
                      ? String(preview.values.name || definition.name)
                      : '示例分组',
                  number: '001',
                  enabled: true,
                },
              ]}
              selected={node}
              onSelect={setNode}
              footer={range.footer(node)}
            />
          )
        }
        total={records.length}
        pageNum={current}
        pageSize={page.size}
        onPageChange={(num, size) => setPage({ num, size })}
        columnFilters={filters}
        columnSort={sort}
        onColumnSortChange={(next) => {
          setSort(next);
          resetPage();
        }}
        onColumnFiltersChange={(next) => {
          setFilters(next);
          resetPage();
        }}
        onQuickSearch={(next) => {
          setKeyword(next);
          resetPage();
        }}
        filterSummary={keyword ? '关键字：' + keyword : undefined}
        onAddNew={definition.operations.includes('save') ? operation('save') : undefined}
        onDelete={definition.operations.includes('delete') ? operation('delete') : undefined}
        onRefresh={operation('refresh')}
        rowActions={links.length ? () => links : undefined}
        toolbarActions={
          lookup
            ? []
            : buttons.length || definition.masterData
              ? [
                  { builtin: 'add' },
                  ...masterDefaults,
                  ...buttons,
                  { builtin: 'refresh' },
                  ...(!definition.masterData &&
                  !configured.some((command) => command.operation === 'delete')
                    ? [{ builtin: 'delete' as const }]
                    : []),
                ]
              : undefined
        }
        open={() => (design ? design.select('table') : onPreviewAction?.('detail'))}
      />
    </PageTabTitleContext.Provider>
  );
}

export default function BillTable(props: BillTableProps) {
  if (!('preview' in props)) return <TableBody {...props} />;
  const definition = props.lookup ? lookupView(props.definition) : props.definition;
  const { quick, common, advanced, defaultFilters, detailId } = listViewOf(definition);
  return (
    <PreviewTable
      key={JSON.stringify([props.lookup, quick, common, advanced, defaultFilters, detailId])}
      {...props}
      definition={definition}
    />
  );
}
