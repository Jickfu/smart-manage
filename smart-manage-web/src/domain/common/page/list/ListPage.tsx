import type { ReactNode } from 'react';
import { useEffect, useMemo } from 'react';
import { PageNotice, type PageNoticeConfig } from '@/domain/common/component/PageNotice';
import type { TableProps } from 'antd';
import { Button, Spin, Table } from 'antd';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import SettingOutlined from '@ant-design/icons/SettingOutlined';
import type { ColumnsType, SorterResult, TableRowSelection } from 'antd/es/table/interface';
import ListFilterBar from './ListFilterBar';
import ListTableShell from './ListTableShell';
import type { AccessResource } from '../access/access';
import { PageActionBar } from '../command/PageActionBar';
import { type PageAction } from '../command/pageActions';
import './ListPage.css';
import { usePageTabTitle } from '../tab/usePageTabTitle';
import ColumnSettingsModal from './ColumnSettingsModal';
import ListFilterSummary from './ListFilterSummary';
import ListExpandedFilters from './ListExpandedFilters';
import type { ListColumnFeatures, ListFilterCondition, ListSortCondition } from './listQuery';
import { createFilterSummaryLabel, useListColumnFeatures } from './useListColumnFeatures';
import { useListColumnSettings } from './useListColumnSettings';

interface StandardListPermissions {
  save: string;
  delete?: string;
  enable?: string;
  disable?: string;
}

interface ListPageProps<T> {
  title: string;
  /** 整页说明，固定在搜索与工具栏上方。 */
  notice?: PageNoticeConfig;
  /** 仅作用于表格的说明；左树右表时只占右侧区域。 */
  tableNotice?: PageNoticeConfig;
  /** 过滤区内容。与预置列筛选组合时，直接传入追加的 ListFilterField。 */
  filterContent?: ReactNode;
  /** 首次打开时展开过滤区，默认收起；切换页签保留当前状态。 */
  defaultFilterExpanded?: boolean;
  /** 高频筛选字段，按给定顺序展示；未声明时仅保留表头筛选。 */
  expandedFilterFields?: readonly string[];
  /** 过滤摘要文案 */
  filterSummary?: ReactNode;
  /** 完整有序操作声明；省略使用默认按钮，空数组隐藏全部按钮。 */
  toolbarActions?: readonly PageAction<'add' | 'delete' | 'enable' | 'disable' | 'refresh'>[];
  /** 决定操作范围的视图、类别等控件。查询失败时仍可切换范围。 */
  toolbarContext?: ReactNode;
  /** 后置补充命令或简短统计。 */
  toolbarExtra?: ReactNode;
  /** 固定在表头可视区域右侧、不随表头横向滚动的操作。 */
  tableHeaderExtra?: ReactNode;
  /** 传入稳定页面键后启用按当前用户隔离的通用列设置。 */
  columnSettingsKey?: string;
  /** 表头筛选和排序能力，键为列 key 或 dataIndex。 */
  columnFeatures?: ListColumnFeatures;
  /** 已应用的表头筛选条件。 */
  columnFilters?: ListFilterCondition[];
  /** 已应用的服务端排序。 */
  columnSort?: ListSortCondition;
  onColumnFiltersChange?: (filters: ListFilterCondition[]) => void;
  onColumnSortChange?: (sort?: ListSortCondition) => void;
  /** 当前领域的标准列表权限声明 */
  access?: AccessResource<StandardListPermissions>;
  /** 左侧树面板（左树右表布局） */
  treePanel?: ReactNode;
  /** 是否加载中 */
  loading?: boolean;
  /** 是否请求出错 */
  error?: Error | null;
  /** 手动重试 */
  onRetry?: () => void;
  total?: number;
  quickSearchPlaceholder?: string;
  /** 可选的已提交搜索词，用于切换视图后回显或从摘要清除搜索。 */
  quickSearchKeyword?: string;
  pageNum?: number;
  pageSize?: number;
  onAddNew?: () => void;
  onDelete?: () => void;
  onEnable?: () => void;
  onDisable?: () => void;
  enabledCommandLoading?: boolean;
  onRefresh?: () => void;
  onQuickSearch?: (value: string) => void;
  onPageChange?: (pageNum: number, pageSize: number) => void;
  /** 是否显示通用序号列；树形表格通常关闭，避免层级内序号重复。 */
  showSequence?: boolean;
  /** 是否显示分页器；一次性加载完整层级的树形表格应关闭。 */
  showPagination?: boolean;
  /** Ant Design Table 原生展开配置。 */
  expandable?: TableProps<T>['expandable'];
  /** 业务行样式。 */
  rowClassName?: TableProps<T>['rowClassName'];
  /** 数据语义变化时用于重建 Table 内部状态，例如重新应用默认展开行。 */
  tableStateKey?: React.Key;

  /** Table — 行 key */
  rowKey: string | ((record: T) => string);
  /** Table — 列定义（不含勾选列和序号列；至少保留一个未设置 width 的业务列吸收剩余空间） */
  columns: ColumnsType<T>;
  /** Table — 数据源 */
  dataSource: T[];
  /** 勾选模式：不传则不显示勾选列 */
  selectMode?: 'checkbox' | 'radio';
  /** 受控选中 key */
  selectedRowKeys?: React.Key[];
  /** 选中变更 */
  onSelectChange?: (keys: React.Key[]) => void;
  /** 返回 false 的行只读展示，不允许进入批量命令选择集。 */
  isRowSelectable?: (record: T) => boolean;
}

/**
 * 通用列表页框架。
 *
 * 自动注入：
 * - 序号列（`#` 表头，跨页递增）
 * - 勾选列（checkbox / radio，由 selectMode 控制）
 * - Table size="small" 紧凑模式
 * - 加载中 / 错误 / 空数据四态
 */
function ListPage<T>({
  title,
  notice,
  tableNotice,
  filterContent,
  defaultFilterExpanded = false,
  expandedFilterFields = [],
  filterSummary,
  toolbarActions,
  toolbarContext,
  toolbarExtra,
  tableHeaderExtra,
  columnSettingsKey,
  columnFeatures,
  columnFilters = [],
  columnSort,
  onColumnFiltersChange,
  onColumnSortChange,
  access,
  treePanel,
  loading = false,
  error = null,
  onRetry,
  total,
  quickSearchPlaceholder,
  quickSearchKeyword,
  pageNum = 1,
  pageSize = 20,
  onAddNew,
  onDelete,
  onEnable,
  onDisable,
  enabledCommandLoading = false,
  onRefresh,
  onQuickSearch,
  onPageChange,
  showSequence = true,
  showPagination = true,
  expandable,
  rowClassName,
  tableStateKey,
  rowKey,
  columns,
  dataSource,
  selectMode,
  selectedRowKeys,
  onSelectChange,
  isRowSelectable,
}: ListPageProps<T>) {
  usePageTabTitle(title);
  const configuredColumns = useListColumnFeatures({
    columns,
    features: columnFeatures,
    filters: columnFilters,
    sort: columnSort,
    onFiltersChange: onColumnFiltersChange,
  });
  const columnSettings = useListColumnSettings(configuredColumns, columnSettingsKey);
  const rowSelection: TableRowSelection<T> | undefined = useMemo(
    () =>
      selectMode
        ? {
            type: selectMode,
            preserveSelectedRowKeys: selectMode === 'checkbox',
            selectedRowKeys,
            onChange: (keys) => onSelectChange?.(keys),
            columnWidth: 36,
            fixed: true,
            getCheckboxProps: isRowSelectable
              ? (record) => ({ disabled: !isRowSelectable(record) })
              : undefined,
          }
        : undefined,
    [isRowSelectable, selectMode, selectedRowKeys, onSelectChange],
  );

  /** 点击行选中/取消选中 */
  const onRow = useMemo(
    () =>
      selectMode && onSelectChange
        ? (record: T) => ({
            onClick: (event: React.MouseEvent) => {
              // 点击编码等行内控件只执行控件操作，不能把浏览过的记录带进跨页批量命令。
              if (
                event.target instanceof Element &&
                event.target.closest(
                  'button, a, input, select, textarea, label, [contenteditable="true"], [role="button"], [role="link"], [role="checkbox"], [role="radio"], [role="switch"]',
                )
              ) {
                return;
              }
              if (isRowSelectable && !isRowSelectable(record)) return;
              const key =
                typeof rowKey === 'function' ? rowKey(record) : String(record[rowKey as keyof T]);
              const prevKeys = selectedRowKeys ?? [];

              let nextKeys: React.Key[];
              if (selectMode === 'radio') {
                // 单选：点击同一行不做取消，点不同行切换
                nextKeys = prevKeys.includes(key) ? prevKeys : [key];
              } else {
                // 多选：点击切换该行的选中状态
                nextKeys = prevKeys.includes(key)
                  ? prevKeys.filter((existingKey) => existingKey !== key)
                  : [...prevKeys, key];
              }
              onSelectChange?.(nextKeys);
            },
          })
        : undefined,
    [isRowSelectable, selectMode, rowKey, onSelectChange, selectedRowKeys],
  );

  // 注入序号列 + 业务列（pageNum/pageSize 变化时更新序号公式）
  const fullColumns: ColumnsType<T> = useMemo(
    () =>
      showSequence
        ? [
            {
              title: '#',
              width: 44,
              className: 'sm-list-sequence-column',
              align: 'center' as const,
              fixed: 'left' as const,
              render: (_text: unknown, _record: T, index: number) =>
                (pageNum - 1) * pageSize + index + 1,
            },
            ...columnSettings.displayedColumns,
          ]
        : columnSettings.displayedColumns,
    [columnSettings.displayedColumns, pageNum, pageSize, showSequence],
  );

  // 空 Fragment 仍是真值；没有表头操作时传 null，避免外壳渲染空白操作块。
  const resolvedTableHeaderExtra =
    tableHeaderExtra || columnSettings.enabled ? (
      <>
        {tableHeaderExtra}
        {columnSettings.enabled && (
          <Button
            type="text"
            icon={<SettingOutlined />}
            title="列设置"
            aria-label="列设置"
            onClick={() => columnSettings.setOpen(true)}
          />
        )}
      </>
    ) : null;

  const resolvedFilterSummary = (
    <div className="sm-list-filter-summary-combined">
      {filterSummary}
      {columnFilters.length > 0 && (
        <ListFilterSummary
          items={columnFilters.map((filter) => ({
            key: `column-${filter.field}`,
            label: createFilterSummaryLabel(filter, columnFeatures?.[filter.field]),
            onRemove: () =>
              onColumnFiltersChange?.(columnFilters.filter((item) => item.field !== filter.field)),
          }))}
        />
      )}
    </div>
  );
  const resolvedFilterContent =
    columnFeatures &&
    onColumnFiltersChange &&
    expandedFilterFields.some((field) => columnFeatures[field]?.filter) ? (
      <ListExpandedFilters
        fields={expandedFilterFields}
        features={columnFeatures}
        filters={columnFilters}
        onChange={onColumnFiltersChange}
      >
        {filterContent}
      </ListExpandedFilters>
    ) : (
      filterContent
    );

  const resolveRowClassName: TableProps<T>['rowClassName'] = (record, index, indent) => {
    const businessClass =
      typeof rowClassName === 'function' ? rowClassName(record, index, indent) : rowClassName;
    return businessClass ?? '';
  };

  const handleTableChange: TableProps<T>['onChange'] = (_pagination, _filters, sorter, extra) => {
    if (extra.action !== 'sort') return;
    const activeSorter = (Array.isArray(sorter) ? sorter[0] : sorter) as SorterResult<T>;
    if (!activeSorter?.order || activeSorter.columnKey === undefined) {
      onColumnSortChange?.(undefined);
      return;
    }
    onColumnSortChange?.({
      field: String(activeSorter.columnKey),
      order: activeSorter.order === 'ascend' ? 'ASC' : 'DESC',
    });
  };

  // 目录、组织树等辅助查询也可能阻断整页，恢复时不能重新带出之前的批量操作对象。
  useEffect(() => {
    if (error && selectMode === 'checkbox' && selectedRowKeys?.length) onSelectChange?.([]);
  }, [error, selectMode, selectedRowKeys, onSelectChange]);

  // 错误态省略顶部提示，给筛选栏所在容器固定 key，避免重试前后丢失搜索输入和展开状态。
  const filterBar = (
    <ListFilterBar
      title={title}
      filterContent={resolvedFilterContent}
      defaultExpanded={defaultFilterExpanded}
      filterSummary={resolvedFilterSummary}
      quickSearchPlaceholder={quickSearchPlaceholder}
      quickSearchKeyword={quickSearchKeyword}
      onQuickSearch={onQuickSearch}
    />
  );
  if (error) {
    return (
      <section className="sm-common-page sm-list-page">
        <div className="sm-list-top" key="filters">
          {filterBar}
          {toolbarContext && <div className="sm-list-toolbar">{toolbarContext}</div>}
        </div>
        <div className="sm-list-main">
          <RequestErrorState error={error} onRetry={onRetry} />
        </div>
      </section>
    );
  }

  return (
    <section className="sm-common-page sm-list-page">
      <PageNotice notice={notice} />
      <div className="sm-list-top" key="filters">
        {filterBar}
        <div className="sm-list-toolbar">
          {toolbarContext}
          <PageActionBar
            prefix={access?.prefix}
            declaration={toolbarActions}
            builtins={[
              ...(onAddNew
                ? [
                    {
                      key: 'add',
                      label: '新增',
                      permission: access?.permissions.save,
                      type: 'primary' as const,
                      onClick: onAddNew,
                    },
                  ]
                : []),
              ...(onDelete
                ? [
                    {
                      key: 'delete',
                      label: '删除',
                      permission: access?.permissions.delete,
                      danger: true,
                      onClick: onDelete,
                    },
                  ]
                : []),
              ...(onEnable
                ? [
                    {
                      key: 'enable',
                      label: '启用',
                      permission: access?.permissions.enable,
                      disabled: (selectedRowKeys?.length ?? 0) === 0,
                      loading: enabledCommandLoading,
                      onClick: onEnable,
                    },
                  ]
                : []),
              ...(onDisable
                ? [
                    {
                      key: 'disable',
                      label: '禁用',
                      permission: access?.permissions.disable,
                      disabled: (selectedRowKeys?.length ?? 0) === 0,
                      loading: enabledCommandLoading,
                      onClick: onDisable,
                    },
                  ]
                : []),
              ...(onRefresh
                ? [
                    {
                      key: 'refresh',
                      label: '刷新',
                      type: 'primary' as const,
                      onClick: () => {
                        if (selectMode === 'checkbox') onSelectChange?.([]);
                        return onRefresh();
                      },
                    },
                  ]
                : []),
            ]}
          />
          {toolbarExtra}
        </div>
      </div>

      <div className="sm-list-main">
        <Spin spinning={loading}>
          <ListTableShell
            table={
              <Table<T>
                key={tableStateKey}
                className="sm-list-table sm-table-fill"
                rowKey={rowKey}
                rowSelection={rowSelection}
                onRow={onRow}
                columns={fullColumns}
                onChange={handleTableChange}
                dataSource={dataSource}
                expandable={expandable}
                rowClassName={resolveRowClassName}
                size="small"
                pagination={false}
                sticky
                scroll={{ x: 'max-content', y: 1 }}
              />
            }
            total={total}
            selectedCount={selectedRowKeys?.length ?? 0}
            onClearSelection={
              selectMode === 'checkbox' && onSelectChange ? () => onSelectChange([]) : undefined
            }
            pageNum={pageNum}
            pageSize={pageSize}
            onPageChange={onPageChange}
            showPagination={showPagination}
            treePanel={treePanel}
            notice={tableNotice}
            tableHeaderExtra={resolvedTableHeaderExtra}
          />
        </Spin>
      </div>
      {columnSettings.enabled && columnSettings.open && (
        <ColumnSettingsModal
          open={columnSettings.open}
          settings={columnSettings.settings}
          defaults={columnSettings.defaultSettings}
          onCancel={() => columnSettings.setOpen(false)}
          onConfirm={(settings) => {
            columnSettings.confirm(settings);
            // 排序只能在表头查看和取消，隐藏排序列时同步撤销服务端排序。
            if (
              columnSort &&
              settings.some((item) => item.key === columnSort.field && item.hidden)
            ) {
              onColumnSortChange?.(undefined);
            }
          }}
        />
      )}
    </section>
  );
}

export default ListPage;
