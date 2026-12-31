import { useEffect, useRef, useState, type DragEvent, type ReactNode } from 'react';
import { Button, Flex, Input, Select, Tabs, Tree, type TreeDataNode } from 'antd';
import { DATE_FORMAT, beijingNow } from '@/domain/common/component/beijingTime';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import BillTable from '../billRuntime/BillTable';
import { sample } from '../billRuntime/billSample';
import {
  columnKey,
  listSources,
  listViewOf,
  withListView,
  type ListSource,
} from '../billRuntime/listModel';
import type { BillDefinition } from '../billRuntime/types';
import type { BillListView } from '../billRuntime/listTypes';
import { referenceProperties } from '../billRuntime/billValues';
import {
  addListField,
  changeRegion,
  listOutline,
  listSourceType,
  regionOf,
  regions,
  trail,
  type ListRegion,
} from './listDesignModel';
import DesignerWorkspace from './DesignerWorkspace';
import ListProperties from './ListProperties';
import type { DesignCatalog } from './types';
import './listDesigner.css';

interface Props {
  definition: BillDefinition;
  catalog: DesignCatalog;
  installed?: BillDefinition | null;
  onChange: (definition: BillDefinition) => void;
  onSettings: (tab: 'operations' | 'listPlugins') => void;
}

function entityTree(
  definition: BillDefinition,
  sources: Map<string, ListSource>,
  view: BillListView,
  search: string,
  selected: string,
) {
  const region = regionOf(selected);
  const includes = (path: string) =>
    region === 'table'
      ? view.columns.some((column) => column.path === path)
      : view[region].includes(path);
  const matching = (...values: string[]) =>
    values.join(' ').toLowerCase().includes(search.trim().toLowerCase());
  function leaf(source: ListSource, all: boolean): TreeDataNode[] {
    const { field, path, property } = source;
    const properties = referenceProperties(field);
    const title = properties.find((item) => item.id === property)?.name ?? field.name;
    const type = listSourceType(source);
    const visible = all || matching(title, field.key, type, path);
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
        title: (
          <span
            className="sm-bd-list-source"
            draggable
            onDragStart={start}
            title={source.name + ' · ' + field.key + ' · ' + type}
          >
            <span>{title}</span>
            <small>{includes(path) ? '已添加' : type}</small>
          </span>
        ),
        children,
      },
    ];
  }
  return definition.entities.flatMap((entity) => {
    const all = matching(entity.name, entity.key);
    const fields = [...sources.values()].filter(
      (source) => source.entity === entity && !source.property,
    );
    const children = fields
      .filter((source) => !source.system)
      .flatMap((source) => leaf(source, all));
    const systems = fields
      .filter((source) => source.system)
      .flatMap((source) => leaf(source, all || matching('系统字段')));
    if (systems.length)
      children.unshift({
        key: 'sys:fields',
        title: '系统字段',
        selectable: false,
        children: systems,
      });
    return all || children.length
      ? [{ key: 'entity:' + entity.id, title: entity.name, selectable: false, children }]
      : [];
  });
}

export default function ListDesigner({ definition, onChange, onSettings }: Props) {
  const feedback = useOperationFeedback();
  const [picked, setPicked] = useState('list');
  const [tab, setTab] = useState('entity');
  const [search, setSearch] = useState('');
  const canvas = useRef<HTMLDivElement>(null);
  const pathBar = useRef<HTMLElement>(null);
  const view = listViewOf(definition);
  const sources = listSources(definition);
  const root = listOutline(definition, view, sources);
  const selectedPath = trail(root, picked);
  const path = selectedPath.length ? selectedPath : [root];
  const selected = path.at(-1)!.key;
  const region = regionOf(selected);
  const column = view.columns.find((item) => columnKey(item) === selected);
  const fieldPath =
    column?.path ??
    (selected.startsWith(region + ':') ? selected.slice(region.length + 1) : undefined);
  const change = (next: BillListView) => onChange(withListView(definition, next));
  const add = (id: string, target: ListRegion = region, before?: string) => {
    const source = sources.get(id);
    if (!source) return;
    const result = addListField(view, source, target, before);
    if (typeof result === 'string') {
      feedback.warning(result);
      return;
    }
    if (result.next) change(result.next);
    setPicked(result.selected);
  };
  const drop = (event: DragEvent, target: ListRegion) => {
    event.preventDefault();
    event.stopPropagation();
    add(event.dataTransfer.getData('text/plain'), target);
  };
  const manipulate = (direction: number) => {
    if (
      !direction &&
      column &&
      definition.plugins.some(
        (binding) =>
          binding.event.startsWith('list.') &&
          Object.values(binding.bindings).includes(column.path),
      )
    ) {
      feedback.warning('请先解除列表界面插件对该列的字段绑定');
      return;
    }
    if (
      !direction &&
      column &&
      definition.commands?.some(
        (command) =>
          command.enabledWhen?.fieldId === column.path &&
          command.positions.some((position) => position !== 'edit'),
      )
    ) {
      feedback.warning('请先解除自定义操作对该列的条件引用');
      return;
    }
    const next = changeRegion(view, selected, direction);
    if (!next) return;
    change(next);
    if (!direction) setPicked(region);
  };
  useEffect(() => {
    pathBar.current?.lastElementChild?.scrollIntoView?.({ block: 'nearest', inline: 'nearest' });
    canvas.current
      ?.querySelector('.sm-bd-list-picked')
      ?.scrollIntoView?.({ block: 'nearest', inline: 'nearest' });
  }, [selected]);
  const tree = entityTree(definition, sources, view, search, selected);
  const left = (
    <aside className="sm-bd-panel">
      <Tabs
        size="small"
        activeKey={tab}
        centered
        items={[
          { key: 'entity', label: '实体' },
          { key: 'outline', label: '大纲' },
        ]}
        onChange={setTab}
      />
      {tab === 'entity' && (
        <div className="sm-bd-search">
          <Input
            placeholder="搜索名称、编码或类型"
            allowClear
            value={search}
            onChange={(event) => setSearch(event.target.value)}
          />
          <div className="sm-bd-list-target">
            添加到
            <Select<ListRegion>
              aria-label="添加到"
              value={region}
              onChange={setPicked}
              options={Object.entries(regions).map(([value, label]) => ({ value, label }))}
            />
          </div>
        </div>
      )}
      <div className="sm-bd-panel-body">
        <div hidden={tab !== 'entity'}>
          <Tree
            key={search || 'entity'}
            treeData={tree}
            blockNode
            defaultExpandAll={!!search}
            defaultExpandedKeys={
              search
                ? undefined
                : ['sys:fields', ...definition.entities.map((entity) => 'entity:' + entity.id)]
            }
            selectedKeys={fieldPath ? [fieldPath] : []}
            onSelect={(_keys, info) => add(String(info.node.key))}
          />
        </div>
        <div hidden={tab !== 'outline'}>
          <Tree
            blockNode
            defaultExpandAll
            treeData={[root]}
            selectedKeys={[selected]}
            onSelect={(_keys, info) => setPicked(String(info.node.key))}
          />
        </div>
      </div>
    </aside>
  );
  const right = (
    <aside className="sm-bd-panel">
      <ListProperties
        definition={definition}
        view={view}
        selected={selected}
        sources={sources}
        change={change}
        settings={onSettings}
      />
    </aside>
  );
  function targetButton(target: ListRegion, label: ReactNode) {
    return (
      <Button
        key={target}
        type={region === target ? 'link' : 'text'}
        onClick={() => setPicked(target)}
        onDragOver={(event) => event.preventDefault()}
        onDrop={(event) => drop(event, target)}
      >
        {label}
      </Button>
    );
  }
  return (
    <DesignerWorkspace left={left} right={right}>
      <section className="sm-bd-middle">
        <div className="sm-bd-canvas-tools">
          <Flex wrap>
            {(Object.keys(regions) as ListRegion[]).map((key) => targetButton(key, regions[key]))}
          </Flex>
          <Flex wrap>
            <Button
              type="text"
              disabled={!changeRegion(view, selected, -1)}
              onClick={() => manipulate(-1)}
            >
              前移
            </Button>
            <Button
              type="text"
              disabled={!changeRegion(view, selected, 1)}
              onClick={() => manipulate(1)}
            >
              后移
            </Button>
            <Button type="text" disabled={!fieldPath} onClick={() => manipulate(0)}>
              移除
            </Button>
            <Button type="text" onClick={() => onSettings('listPlugins')}>
              列表界面插件
            </Button>
          </Flex>
        </div>
        <div
          className="sm-bd-canvas"
          ref={canvas}
          onDragOver={(event) => event.preventDefault()}
          onDrop={(event) => {
            const target = event.target;
            if (!(target instanceof Element)) return;
            // 命中公共列表自身的查询区，也能像顶部的投放按钮一样添加字段。
            if (target.closest('.sm-list-filter-search')) drop(event, 'quick');
            else if (target.closest('.sm-list-filter')) drop(event, 'common');
            else if (target.closest('.sm-bill-advanced-trigger')) drop(event, 'advanced');
            else drop(event, 'table');
          }}
        >
          <div className="sm-bd-list-canvas">
            <BillTable
              definition={definition}
              preview={sample(definition, beijingNow().format(DATE_FORMAT))}
              design={{
                selected,
                select: setPicked,
                drop: (id, before) => add(id, 'table', before),
              }}
            />
          </div>
        </div>
        <nav className="sm-bd-path" aria-label="列表路径" ref={pathBar}>
          {path.map((node) => (
            <button key={node.key} type="button" onClick={() => setPicked(node.key)}>
              {node.title}
            </button>
          ))}
        </nav>
      </section>
    </DesignerWorkspace>
  );
}
