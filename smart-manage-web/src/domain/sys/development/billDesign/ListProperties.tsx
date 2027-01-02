import { useState, type ReactNode } from 'react';
import { Button, Input, InputNumber, Select, Switch, Tabs } from 'antd';
import { BillFilterEditor } from '../billRuntime/BillListFilters';
import {
  canFilterColumn,
  canSort,
  columnKey,
  grouped,
  labelOf,
  queryable,
  type ListSource,
} from '../billRuntime/listModel';
import type { BillListColumn, BillListView } from '../billRuntime/listTypes';
import type { BillDefinition } from '../billRuntime/types';
import {
  aggregates,
  columnFormats,
  listSourceType,
  regionOf,
  regionPosition,
  regions,
} from './listDesignModel';
import PanelGroups from './PanelGroups';
import Property from './Property';

interface Props {
  definition: BillDefinition;
  view: BillListView;
  selected: string;
  sources: Map<string, ListSource>;
  change: (view: BillListView) => void;
  settings: (tab: 'listPlugins' | 'operations') => void;
}
function setting(label: string, control: ReactNode) {
  return <Property title={label}>{control}</Property>;
}
function options(map: Record<string, string>) {
  return Object.entries(map).map(([value, label]) => ({ value, label }));
}

export default function ListProperties({
  definition,
  view,
  selected,
  sources,
  change,
  settings,
}: Props) {
  const [filter, setFilter] = useState<'defaultFilters' | 'fixedFilters'>();
  const [tab, setTab] = useState('property');
  const column = view.columns.find((item) => columnKey(item) === selected);
  const region = regionOf(selected);
  const { index, count } = regionPosition(view, selected);
  const path =
    column?.path ?? (selected.startsWith(region + ':') ? selected.slice(region.length + 1) : '');
  const source = sources.get(path);
  const update = (patch: Partial<BillListView>) => change({ ...view, ...patch });
  function changeColumn(patch: Partial<BillListColumn>) {
    const clearSort = patch.sortable === false && view.sortId === column?.id;
    update({
      columns: view.columns.map((item) => (item === column ? { ...column, ...patch } : item)),
      ...(clearSort ? { sortId: null, sortOrder: null } : {}),
    });
  }
  function detailChanged(detailId?: string) {
    const columns = view.columns.map((item) =>
      sources.get(item.path)?.entity.id === detailId ? { ...item, aggregate: null } : item,
    );
    update({ columns, detailId: detailId ?? null });
  }
  const groups: { key: string; label: string; children: ReactNode }[] = [];
  const summary =
    column && source
      ? labelOf(column, source)
      : (source?.name ??
        (selected === 'toolbar' || selected.startsWith('action:')
          ? '操作栏'
          : selected === 'query'
            ? '查询区'
            : selected === 'list'
              ? definition.name + '列表'
              : regions[region]));
  function group(key: string, label: string, children: ReactNode) {
    groups.push({ key, label, children });
  }
  if (tab === 'actions') {
    group(
      'plugins',
      '列表事件',
      <>
        {setting(
          '生效绑定',
          definition.plugins.filter((item) => item.enabled && item.event.startsWith('list.'))
            .length + ' 项',
        )}
        {setting(
          '查询与选择',
          <Button type="link" onClick={() => settings('listPlugins')}>
            列表界面插件
          </Button>,
        )}
        {setting(
          definition.masterData ? '资料操作' : '单据操作',
          <Button type="link" onClick={() => settings('operations')}>
            配置操作
          </Button>,
        )}
      </>,
    );
  } else if (column && source) {
    const { field } = source;
    const formats = columnFormats(source);
    group(
      'column',
      '列属性',
      <>
        {setting('实体', source.entity.name)}
        {setting('来源字段', source.name)}
        {setting('数据类型', listSourceType(source))}
        {setting(
          '列标题',
          <Input
            aria-label="列标题"
            value={column.title ?? ''}
            placeholder={source.name}
            maxLength={100}
            onChange={(event) => changeColumn({ title: event.target.value })}
          />,
        )}
        {grouped(source, view) &&
          setting(
            '分录取值',
            <Select
              aria-label="分录取值"
              value={column.aggregate ?? 'FIRST'}
              options={aggregates(source)}
              onChange={(aggregate) => changeColumn({ aggregate })}
            />,
          )}
        {setting(
          '默认显示',
          <Switch
            aria-label="默认显示"
            checked={!column.hidden}
            onChange={(visible) => changeColumn({ hidden: !visible })}
          />,
        )}
        {setting(
          '打开详情',
          <Switch
            aria-label="打开详情"
            checked={!!column.link}
            onChange={(link) => changeColumn({ link })}
          />,
        )}
        {canSort(field) &&
          setting(
            '允许排序',
            <Switch
              aria-label="允许排序"
              checked={!!column.sortable}
              onChange={(sortable) => changeColumn({ sortable })}
            />,
          )}
        {source.property && setting('属性排序', '不支持跨对象排序')}
        {source.property &&
          !canFilterColumn(source) &&
          setting(
            '表头筛选',
            queryable(source) ? '请在查询区按枚举编码筛选' : '多选引用属性仅供展示',
          )}
        {canFilterColumn(source) &&
          setting(
            '表头筛选',
            <Switch
              aria-label="表头筛选"
              checked={!!column.filterable}
              onChange={(filterable) => changeColumn({ filterable })}
            />,
          )}
      </>,
    );
    group(
      'layout',
      '样式与布局',
      <>
        {setting(
          '列宽',
          <InputNumber
            aria-label="列宽"
            min={40}
            max={600}
            precision={0}
            placeholder="自动"
            value={column.width}
            onChange={(width) => changeColumn({ width })}
          />,
        )}
        {setting(
          '对齐方式',
          <Select
            aria-label="对齐方式"
            placeholder="自动"
            allowClear
            value={column.align ?? null}
            options={options({ left: '居左', center: '居中', right: '居右' })}
            onChange={(align) => changeColumn({ align })}
          />,
        )}
        {setting(
          '固定列',
          <Select
            aria-label="固定列"
            placeholder="不固定"
            allowClear
            value={column.fixed ?? null}
            options={options({ left: '左侧', right: '右侧' })}
            onChange={(fixed) => changeColumn({ fixed })}
          />,
        )}
        {formats &&
          setting(
            '显示格式',
            <Select
              aria-label="显示格式"
              placeholder="标准"
              allowClear
              value={column.format ?? null}
              options={options(formats)}
              onChange={(format) => changeColumn({ format })}
            />,
          )}
      </>,
    );
  } else if (selected === 'toolbar' || selected.startsWith('action:')) {
    group(
      'toolbar',
      '操作栏',
      <>
        {setting('新增', definition.operations.includes('save') ? '按权限显示' : '未启用保存')}
        {definition.masterData
          ? setting('启用、停用', '按权限及选中行状态显示')
          : setting('删除', definition.operations.includes('delete') ? '按权限显示' : '未启用')}
        {setting('刷新', '始终显示')}
        {setting(
          '操作权限',
          <Button type="link" onClick={() => settings('operations')}>
            配置操作
          </Button>,
        )}
      </>,
    );
  } else {
    if (selected === 'list' || selected === 'table') {
      group(
        'table',
        '表格',
        <>
          {!definition.masterData &&
            setting(
              '分页方式',
              <Select
                aria-label="分页方式"
                value={view.detailId ?? null}
                placeholder="按单据"
                allowClear
                options={definition.entities
                  .slice(1)
                  .map((entity) => ({ value: entity.id, label: '按' + entity.name + '明细' }))}
                onChange={detailChanged}
              />,
            )}
          {setting(
            '默认排序',
            <Select
              aria-label="默认排序"
              value={view.sortId ?? null}
              placeholder={definition.masterData ? '按资料 ID 倒序' : '按单据 ID 倒序'}
              allowClear
              options={view.columns
                .filter((item) => item.sortable)
                .map((item) => ({
                  value: item.id,
                  label: item.title || sources.get(item.path)?.name,
                }))}
              onChange={(sortId) =>
                update({ sortId, sortOrder: sortId ? (view.sortOrder ?? 'ASC') : null })
              }
            />,
          )}
          {view.sortId &&
            setting(
              '排序方向',
              <Select
                aria-label="排序方向"
                value={view.sortOrder}
                options={options({ ASC: '升序', DESC: '降序' })}
                onChange={(sortOrder) => update({ sortOrder })}
              />,
            )}
        </>,
      );
    }
    if (source)
      group(
        'field',
        regions[region],
        <>
          {setting('来源字段', source.name)}
          {setting('字段编码', source.field.key)}
          {setting('数据类型', listSourceType(source))}
        </>,
      );
    group(
      'search',
      '查询设置',
      <>
        {setting(
          '快捷匹配',
          <Select
            aria-label="快捷匹配"
            value={view.match ?? 'CONTAINS'}
            options={options({ CONTAINS: '包含', EQ: '相等', STARTS_WITH: '开头是' })}
            onChange={(match) => update({ match })}
          />,
        )}
        {definition.entities.length > 1 &&
          setting(
            '分录条件',
            <Select
              aria-label="分录条件"
              value={view.separateRows ? 'any' : 'same'}
              options={options({ same: '同一行满足', any: '可分别满足' })}
              onChange={(value) => update({ separateRows: value === 'any' })}
            />,
          )}
        {setting(
          '固定条件',
          <Button type="link" onClick={() => setFilter('fixedFilters')}>
            配置（{view.fixedFilters.length}）
          </Button>,
        )}
        {setting(
          '默认条件',
          <Button
            type="link"
            disabled={!view.common.length && !view.advanced.length}
            onClick={() => setFilter('defaultFilters')}
          >
            配置（{view.defaultFilters.length}）
          </Button>,
        )}
      </>,
    );
  }
  return (
    <>
      <Tabs
        size="small"
        centered
        activeKey={tab}
        onChange={setTab}
        items={[
          { key: 'property', label: '属性' },
          { key: 'actions', label: '动作' },
        ]}
      />
      <div className="sm-bd-panel-body">
        <div className="sm-bd-property-head">
          {summary}
          {index >= 0 && (
            <span>
              （{index + 1} / {count}）
            </span>
          )}
        </div>
        {!view.columns.some((item) => !item.hidden && !item.fixed && !item.width) && (
          <div className="sm-bd-list-width-hint" role="alert">
            请保留一列可见、未固定的自动宽度列。
          </div>
        )}
        <PanelGroups scope={'list-' + tab} items={groups} />
      </div>
      {filter && (
        <BillFilterEditor
          commonDefaults={filter === 'defaultFilters' ? view.common : undefined}
          title={filter === 'defaultFilters' ? '默认条件' : '固定条件'}
          design
          sources={[...sources.values()].filter(
            (item) =>
              queryable(item) &&
              (filter === 'fixedFilters' ||
                view.common.includes(item.path) ||
                view.advanced.includes(item.path)),
          )}
          filters={view[filter]}
          onCancel={() => setFilter(undefined)}
          onChange={(items) => {
            update({ [filter]: items });
            setFilter(undefined);
          }}
        />
      )}
    </>
  );
}
