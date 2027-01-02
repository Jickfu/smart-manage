import { useEffect, useRef, useState, type DragEvent, type ReactNode } from 'react';
import { Button, Flex, Tabs, Tree, type TreeProps } from 'antd';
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
import ListEntityTree from './ListEntityTree';
import {
  addListField,
  addListFields,
  changeRegion,
  listOutline,
  regionPosition,
  reorderRegion,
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

export default function ListDesigner({ definition, onChange, onSettings }: Props) {
  const feedback = useOperationFeedback();
  const [picked, setPicked] = useState('list');
  const [tab, setTab] = useState('entity');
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
  const addBatch = (items: ListSource[]) => {
    const result = addListFields(view, items, region);
    if (typeof result === 'string') {
      feedback.warning(result);
      return false;
    }
    change(result.next);
    setPicked(result.selected);
    return true;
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
  const { index, count } = regionPosition(view, selected);
  const move: TreeProps['onDrop'] = (event) => {
    if (!event.dropToGap) return;
    const key = String(event.dragNode.key);
    const before = event.dropPosition < Number(event.node.pos.split('-').at(-1));
    const next = reorderRegion(view, key, String(event.node.key), before);
    if (!next) return;
    change(next);
    setPicked(key);
  };
  useEffect(() => {
    pathBar.current?.lastElementChild?.scrollIntoView?.({ block: 'nearest', inline: 'nearest' });
    canvas.current
      ?.querySelector('.sm-bd-list-picked')
      ?.scrollIntoView?.({ block: 'nearest', inline: 'nearest' });
  }, [selected, index]);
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
      <div className="sm-bd-list-entities" hidden={tab !== 'entity'}>
        <ListEntityTree
          definition={definition}
          view={view}
          sources={sources}
          region={region}
          fieldPath={fieldPath}
          onTarget={setPicked}
          onAdd={add}
          onBatch={addBatch}
        />
      </div>
      <div className="sm-bd-panel-body" hidden={tab !== 'outline'}>
        <Tree
          blockNode
          defaultExpandAll
          treeData={[root]}
          draggable={{ nodeDraggable: (node) => regionPosition(view, String(node.key)).index >= 0 }}
          allowDrop={({ dragNode, dropNode, dropPosition }) => {
            const source = String(dragNode.key);
            const target = String(dropNode.key);
            return (
              dropPosition !== 0 &&
              regionOf(source) === regionOf(target) &&
              regionPosition(view, target).index >= 0
            );
          }}
          onDrop={move}
          selectedKeys={[selected]}
          onSelect={(_keys, info) => setPicked(String(info.node.key))}
        />
        <div className="sm-bd-note">在同一区域内拖动字段可调整顺序。</div>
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
            <Button type="text" disabled={index <= 0} onClick={() => manipulate(-1)}>
              前移
            </Button>
            <Button
              type="text"
              disabled={index < 0 || index >= count - 1}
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
