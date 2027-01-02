import { useState, type DragEvent } from 'react';
import { Button, Flex, Input, Select, Tree, type TreeDataNode } from 'antd';
import type { ListSource } from '../billRuntime/listModel';
import type { BillDefinition } from '../billRuntime/types';
import type { BillListView } from '../billRuntime/listTypes';
import { referenceProperties } from '../billRuntime/billValues';
import { listFieldIssue, listSourceType, regions, type ListRegion } from './listDesignModel';

interface Props {
  definition: BillDefinition;
  view: BillListView;
  sources: Map<string, ListSource>;
  region: ListRegion;
  fieldPath?: string;
  onTarget: (region: ListRegion) => void;
  onAdd: (id: string) => void;
  onBatch: (items: ListSource[]) => boolean;
}

export default function ListEntityTree({ onTarget, onBatch, ...props }: Props) {
  const [search, setSearch] = useState('');
  const [batch, setBatch] = useState(false);
  return (
    <>
      <div className="sm-bd-search">
        <Input
          aria-label="搜索实体字段"
          placeholder="搜索名称、编码或类型"
          allowClear
          value={search}
          onChange={(event) => setSearch(event.target.value)}
        />
        <div className="sm-bd-list-target">
          添加到
          <Select<ListRegion>
            aria-label="添加到"
            value={props.region}
            onChange={onTarget}
            options={Object.entries(regions).map(([value, label]) => ({ value, label }))}
          />
          <Button type="link" size="small" onClick={() => setBatch(!batch)}>
            {batch ? '取消批量' : '批量添加'}
          </Button>
        </div>
      </div>
      {/* 切换投放区域或退出批量模式后清除勾选，保留搜索词。 */}
      <FieldSelection
        key={props.region + ':' + batch}
        {...props}
        search={search}
        batch={batch}
        onBatch={(items) => {
          if (onBatch(items)) setBatch(false);
        }}
      />
    </>
  );
}

interface SelectionProps extends Omit<Props, 'onTarget' | 'onBatch'> {
  search: string;
  batch: boolean;
  onBatch: (items: ListSource[]) => void;
}

/** 引用字段本身和它的展示属性是独立列，只在实体和系统字段分组上联选当前搜索结果。 */
function FieldSelection({
  definition,
  view,
  sources,
  region,
  fieldPath,
  onAdd,
  onBatch,
  search,
  batch,
}: SelectionProps) {
  const [checked, setChecked] = useState<Set<string>>(new Set());
  const query = search.trim().toLowerCase();
  const matching = (...values: string[]) => values.join(' ').toLowerCase().includes(query);
  const existing = new Set(
    region === 'table' ? view.columns.map((column) => column.path) : view[region],
  );
  const groups = new Map<string, string[]>();
  const shown: string[] = [];
  const selected: ListSource[] = [];
  const halfChecked: string[] = [];
  const checkedKeys: string[] = [];
  function group(
    key: string,
    title: string,
    children: TreeDataNode[],
    start: number,
  ): TreeDataNode {
    const paths = shown.slice(start);
    groups.set(key, paths);
    const count = paths.filter((path) => checked.has(path)).length;
    if (count && count === paths.length) checkedKeys.push(key);
    else if (count) halfChecked.push(key);
    return { key, title, children, selectable: false, disableCheckbox: !paths.length };
  }
  function leaf(source: ListSource, all: boolean): TreeDataNode[] {
    const { field, path, property } = source;
    const properties = referenceProperties(field);
    const title = properties.find((item) => item.id === property)?.name ?? field.name;
    const type = listSourceType(source);
    const visible = all || matching(title, field.key, type, path);
    const added = existing.has(path);
    const issue = listFieldIssue(view, source, region);
    // 在搜索结果中保留引用字段作为路径，但分组勾选时不附带未命中搜索的父字段。
    if (!added && !issue) {
      if (visible) shown.push(path);
      if (checked.has(path)) {
        selected.push(source);
        checkedKeys.push(path);
      }
    }
    const children = property
      ? []
      : properties.flatMap(({ id }) => {
          const child = sources.get(path + '.' + id);
          return child ? leaf(child, visible) : [];
        });
    if (!visible && !children.length) return [];
    const start = (event: DragEvent) => {
      event.dataTransfer.setData('text/plain', path);
      event.dataTransfer.effectAllowed = 'copy';
    };
    return [
      {
        key: path,
        disableCheckbox: added || !!issue || !visible,
        title: (
          <span
            className="sm-bd-list-source"
            draggable={!batch}
            onDragStart={batch ? undefined : start}
            title={[source.name, field.key, type, issue].filter(Boolean).join(' · ')}
          >
            <span>{title}</span>
            <small>{added ? '已添加' : issue ? '不可用' : type}</small>
          </span>
        ),
        children,
      },
    ];
  }
  const tree = definition.entities.flatMap((entity) => {
    const all = matching(entity.name, entity.key);
    const start = shown.length;
    const fields = [...sources.values()].filter(
      (source) => source.entity === entity && !source.property,
    );
    const systems = fields
      .filter((source) => source.system)
      .flatMap((source) => leaf(source, all || matching('系统字段')));
    const children = systems.length ? [group('sys:fields', '系统字段', systems, start)] : [];
    children.push(
      ...fields.filter((source) => !source.system).flatMap((source) => leaf(source, all)),
    );
    return all || children.length
      ? [group('entity:' + entity.id, entity.name, children, start)]
      : [];
  });
  const check = (key: string, active: boolean) => {
    const next = new Set(checked);
    for (const path of groups.get(key) ?? [key]) {
      if (active) next.add(path);
      else next.delete(path);
    }
    setChecked(next);
  };
  return (
    <>
      {batch && (
        <Flex className="sm-bd-list-batch" align="center" justify="space-between">
          <Button
            type="link"
            size="small"
            disabled={!selected.length}
            onClick={() => setChecked(new Set())}
          >
            清空所选
          </Button>
          <Button
            type="primary"
            size="small"
            disabled={!selected.length}
            onClick={() => onBatch(selected)}
          >
            添加所选（{selected.length}）
          </Button>
        </Flex>
      )}
      <div className="sm-bd-panel-body">
        <Tree
          key={query}
          treeData={tree}
          blockNode
          defaultExpandAll={!!query}
          defaultExpandedKeys={
            query
              ? undefined
              : ['sys:fields', ...definition.entities.map((entity) => 'entity:' + entity.id)]
          }
          checkable={batch}
          checkStrictly
          checkedKeys={{ checked: checkedKeys, halfChecked }}
          onCheck={(_keys, info) => check(String(info.node.key), info.checked)}
          selectable={!batch}
          selectedKeys={!batch && fieldPath ? [fieldPath] : []}
          onSelect={(_keys, info) => onAdd(String(info.node.key))}
        />
      </div>
    </>
  );
}
