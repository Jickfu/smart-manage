import { useState, type ReactNode } from 'react';
import { Button, Input, Tabs, Tree } from 'antd';
import type { TreeDataNode, TreeProps } from 'antd';
import ApartmentOutlined from '@ant-design/icons/ApartmentOutlined';
import CalendarOutlined from '@ant-design/icons/CalendarOutlined';
import ClockCircleOutlined from '@ant-design/icons/ClockCircleOutlined';
import CheckSquareOutlined from '@ant-design/icons/CheckSquareOutlined';
import ColumnWidthOutlined from '@ant-design/icons/ColumnWidthOutlined';
import ContainerOutlined from '@ant-design/icons/ContainerOutlined';
import DatabaseOutlined from '@ant-design/icons/DatabaseOutlined';
import DeleteOutlined from '@ant-design/icons/DeleteOutlined';
import DollarOutlined from '@ant-design/icons/DollarOutlined';
import EditOutlined from '@ant-design/icons/EditOutlined';
import FieldNumberOutlined from '@ant-design/icons/FieldNumberOutlined';
import FileTextOutlined from '@ant-design/icons/FileTextOutlined';
import PanelGroups from './PanelGroups';
import ProfileOutlined from '@ant-design/icons/ProfileOutlined';
import TagsOutlined from '@ant-design/icons/TagsOutlined';
import TeamOutlined from '@ant-design/icons/TeamOutlined';
import AppstoreOutlined from '@ant-design/icons/AppstoreOutlined';
import IdcardOutlined from '@ant-design/icons/IdcardOutlined';
import LayoutOutlined from '@ant-design/icons/LayoutOutlined';
import SearchOutlined from '@ant-design/icons/SearchOutlined';
import TableOutlined from '@ant-design/icons/TableOutlined';
import UserOutlined from '@ant-design/icons/UserOutlined';
import type { BillControl, BillDefinition } from '../billRuntime/types';
import {
  fieldTypes,
  acceptsTool,
  documentArea,
  attachmentArea,
  systemArea,
  systemFields,
  toolbarArea,
  containers,
  type Tool,
  type Side,
  type Placement,
  type DesignIndex,
} from './model';

const tools: Record<Tool, ReactNode> = {
  Flex: <ColumnWidthOutlined />,
  Card: <AppstoreOutlined />,
  ENUM: <ProfileOutlined />,
  MULTI_ENUM: <TagsOutlined />,
  REFERENCE: <IdcardOutlined />,
  MULTI_REFERENCE: <TeamOutlined />,
  FieldPanel: <LayoutOutlined />,
  EntryTable: <TableOutlined />,
  TEXT: <EditOutlined />,
  Multiline: <FileTextOutlined />,
  INTEGER: <FieldNumberOutlined />,
  DECIMAL: <DollarOutlined />,
  DATE: <CalendarOutlined />,
  DATETIME: <ClockCircleOutlined />,
  BOOLEAN: <CheckSquareOutlined />,
  BASIC: <DatabaseOutlined />,
  USER: <UserOutlined />,
  ORG: <ApartmentOutlined />,
};
const labels = { ...containers, ...fieldTypes, Multiline: '多行文本' };
const groups: { key: string; label: string; items: Tool[] }[] = [
  { key: 'advanced', label: '高级容器', items: ['Card'] },
  { key: 'container', label: '容器控件', items: ['Flex', 'FieldPanel', 'EntryTable'] },
  {
    key: 'value',
    label: '常用字段',
    items: ['TEXT', 'Multiline', 'INTEGER', 'DECIMAL', 'DATE', 'DATETIME', 'BOOLEAN'],
  },
  { key: 'option', label: '选项字段', items: ['ENUM', 'MULTI_ENUM'] },
  {
    key: 'reference',
    label: '引用字段',
    items: ['BASIC', 'REFERENCE', 'MULTI_REFERENCE', 'ORG', 'USER'],
  },
];
interface ToolboxProps {
  preferredTab: string;
  onTabChange: (tab: string) => void;
  definition: BillDefinition;
  index: DesignIndex;
  selected: string;
  installed?: BillDefinition | null;
  onSelect: (id: string) => void;
  onPlace: (action: Placement, target?: string, side?: Side) => void;
  onDrag: (action?: Placement) => void;
  onErase: (id: string, name: string) => void;
}

export default function Toolbox({
  preferredTab,
  onTabChange: setTab,
  definition,
  index,
  selected,
  installed,
  onSelect,
  onPlace,
  onDrag,
  onErase,
}: ToolboxProps) {
  const [queries, setQueries] = useState<Record<string, string>>({});
  const current = index.controls.get(selected);
  const available = groups
    .map((group) => ({
      ...group,
      items: group.items.filter((tool) => current && acceptsTool(definition, current, tool)),
    }))
    .filter((group) => group.items.length);
  const tab = !available.length && preferredTab === 'tools' ? 'outline' : preferredTab;
  const search = queries[tab] ?? '';
  const keyword = search.trim().toLowerCase();
  const matches = (...terms: (string | null | undefined)[]) =>
    terms.some((term) => term?.toLowerCase().includes(keyword));
  const installedIds = new Set(
    installed?.entities.flatMap((entity) => [entity.id, ...entity.fields.map((field) => field.id)]),
  );
  const [collapsed, setCollapsed] = useState<string[]>([]);
  const pick = (action: Placement) => ({
    draggable: true,
    onClick: () => onPlace(action),
    onDragStart: (event: React.DragEvent) => {
      event.dataTransfer.setData('text/plain', '');
      event.dataTransfer.effectAllowed = 'copy';
      onDrag(action);
    },
    onDragEnd: () => onDrag(),
  });
  const palette = available
    .map((group) => ({
      ...group,
      items: group.items.filter((tool) => matches(labels[tool], tool, group.label)),
    }))
    .filter((group) => group.items.length);
  function outline(node: BillControl): TreeDataNode {
    const field = node.fieldId ? index.fields.get(node.fieldId) : undefined;
    return {
      key: node.id,
      title: (
        <span title={field?.key ?? (node.type === 'Field' ? undefined : containers[node.type])}>
          {index.caption(node)}
          {field?.rules?.hidden ? ' · 隐藏' : ''}
          {field?.rules?.readOnly ? ' · 只读' : ''}
          {definition.plugins.some(
            (binding) => binding.triggerId && binding.triggerId === (field?.id ?? node.entityId),
          )
            ? ' · 动作'
            : ''}
        </span>
      ),
      icon: field ? tools[field.type] : node.type === 'Field' ? undefined : tools[node.type],
      children: node.children
        ?.map(outline)
        .filter((child) => !keyword || child.children?.length || matchControl(String(child.key))),
    };
  }
  function matchControl(id: string) {
    const control = index.controls.get(id);
    if (!control) return false;
    const field = control.fieldId ? index.fields.get(control.fieldId) : undefined;
    return matches(
      index.caption(control),
      control.type,
      field?.key,
      field?.name,
      field
        ? fieldTypes[field.type]
        : control.type === 'Field'
          ? undefined
          : containers[control.type],
    );
  }
  const staticNodes: TreeDataNode[] = [
    {
      key: toolbarArea,
      title: '操作栏',
      children: Array.from(index.toolbar)
        .filter(([, item]) => matches(item.operation, item.command?.id, item.name))
        .map(([key, item]) => ({ key, title: item.name })),
    },
    {
      key: systemArea,
      title: '系统信息',
      children: systemFields(definition)
        .filter((item) => matches(item.key, item.name))
        .map((item) => ({ key: systemArea + ':' + item.key, title: item.name })),
    },
  ].filter((item) => item.children.length || matches(item.title));
  const body = outline(definition.layout);
  const root: TreeDataNode = {
    key: documentArea,
    title: definition.name,
    children: [
      ...staticNodes,
      ...(!keyword || body.children?.length || matchControl(definition.layout.id) ? [body] : []),
      ...(definition.attachments && matches('附件', definition.attachments.title)
        ? [{ key: attachmentArea, title: definition.attachments.title || '附件' }]
        : []),
    ],
  };
  const expandable = [...index.controls.keys(), documentArea, toolbarArea, systemArea];
  const ancestors = new Set<string>();
  if (selected !== documentArea) ancestors.add(documentArea);
  if (selected.startsWith(systemArea + ':')) ancestors.add(systemArea);
  if (selected.startsWith(toolbarArea + ':')) ancestors.add(toolbarArea);
  for (let parent = index.parents.get(selected); parent; parent = index.parents.get(parent.id))
    ancestors.add(parent.id);
  const drop: TreeProps['onDrop'] = (event) => {
    const position = event.dropPosition - Number(event.node.pos.split('-').at(-1));
    onPlace(
      { kind: 'move', id: String(event.dragNode.key) },
      String(event.node.key),
      event.dropToGap ? (position < 0 ? 'before' : 'after') : 'inside',
    );
  };
  const missing = (id: string, name: string, icon: ReactNode, allowBind: boolean) => (
    <div className="sm-bd-detached" key={id}>
      <button
        type="button"
        {...(allowBind ? pick({ kind: 'bind', id }) : {})}
        disabled={!allowBind}
        title="添加到布局"
      >
        {icon}
        <span>{name} · 未放置</span>
      </button>
      {installedIds.has(id) ? (
        <span title="已发布，不可删除">已发布</span>
      ) : (
        <Button
          type="text"
          danger
          size="small"
          aria-label={'删除' + name}
          icon={<DeleteOutlined />}
          onClick={() => onErase(id, name)}
        />
      )}
    </div>
  );
  return (
    <aside className="sm-bd-panel" aria-label="设计工具">
      <Tabs
        size="small"
        centered
        activeKey={tab}
        onChange={setTab}
        items={[
          ...(available.length ? [{ key: 'tools', label: '控件' }] : []),
          { key: 'outline', label: '大纲' },
          { key: 'entities', label: '实体' },
        ]}
      />
      <div className="sm-bd-search">
        <Input
          variant="underlined"
          prefix={<SearchOutlined />}
          value={search}
          onChange={(event) => setQueries({ ...queries, [tab]: event.target.value })}
          allowClear
          placeholder={'搜索' + (tab === 'tools' ? '控件' : tab === 'outline' ? '大纲' : '实体')}
        />
      </div>
      <div className="sm-bd-panel-body">
        {tab === 'tools' && (
          <>
            {palette.length ? (
              <PanelGroups
                scope="controls"
                searching={Boolean(keyword)}
                items={palette.map((group) => ({
                  key: group.key,
                  label: group.label,
                  children: (
                    <div className="sm-bd-tools">
                      {group.items.map((tool) => (
                        <button
                          type="button"
                          key={tool}
                          {...pick({ kind: 'create', tool })}
                          aria-label={labels[tool]}
                          title={'添加' + labels[tool]}
                        >
                          {tools[tool]}
                          {labels[tool]}
                        </button>
                      ))}
                    </div>
                  ),
                }))}
              />
            ) : (
              <div className="sm-bd-note">没有匹配的控件</div>
            )}
            <div className="sm-bd-note">拖入画布或点击控件添加。</div>
          </>
        )}
        {tab === 'outline' && (
          <>
            <Tree
              className="sm-bd-outline"
              blockNode
              showIcon
              virtual={false}
              showLine={false}
              treeData={[root]}
              selectedKeys={[selected]}
              expandedKeys={expandable.filter(
                (id) => keyword || ancestors.has(id) || !collapsed.includes(id),
              )}
              onExpand={(keys) =>
                !keyword && setCollapsed(expandable.filter((id) => !keys.includes(id)))
              }
              onSelect={(_, event) => {
                setTab('outline');
                onSelect(String(event.node.key));
              }}
              draggable={{
                nodeDraggable: (node) =>
                  node.key !== definition.layout.id && index.controls.has(String(node.key)),
              }}
              onDrop={drop}
            />
            <div className="sm-bd-note">拖到容器内可调整层级，拖到节点之间可调整顺序。</div>
          </>
        )}
        {tab === 'entities' &&
          definition.entities.map((entity, entityIndex) => {
            const control = entityIndex === 0 ? definition.layout : index.bindings.get(entity.id);
            const all = matches(entity.key, entity.name, entity.tableName);
            const systems =
              entityIndex === 0
                ? systemFields(definition).filter((item) => all || matches(item.key, item.name))
                : [];
            const fields = entity.fields.filter(
              (field) => all || matches(field.name, field.key, field.type, fieldTypes[field.type]),
            );
            if (!all && !systems.length && !fields.length) return null;
            return (
              <div key={entity.id} className="sm-bd-entity">
                {control ? (
                  <button
                    type="button"
                    className="sm-bd-entity-name"
                    onClick={() => onSelect(control.id)}
                  >
                    <ContainerOutlined />
                    {entity.name}
                  </button>
                ) : (
                  missing(entity.id, entity.name, <ContainerOutlined />, true)
                )}
                <div className="sm-bd-entity-table">{entity.tableName}</div>
                {systems.map((item) => (
                  <button
                    key={item.key}
                    type="button"
                    className="sm-bd-entity-field"
                    aria-pressed={selected === systemArea + ':' + item.key}
                    onClick={() => onSelect(systemArea + ':' + item.key)}
                  >
                    <IdcardOutlined />
                    {item.name}
                    <small>系统</small>
                  </button>
                ))}
                {fields.map((field) => {
                  const binding = index.bindings.get(field.id);
                  return binding ? (
                    <button
                      type="button"
                      key={field.id}
                      title={field.key}
                      className="sm-bd-entity-field"
                      aria-pressed={selected === binding.id}
                      onClick={() => onSelect(binding.id)}
                    >
                      {tools[field.type] ?? <IdcardOutlined />}
                      <span>{field.name}</span>
                    </button>
                  ) : (
                    missing(field.id, field.name, tools[field.type], Boolean(control))
                  );
                })}
              </div>
            );
          })}
        {tab === 'entities' && (
          <div className="sm-bd-note">
            点击已放置字段定位控件。先选中所属字段面板或分录，再点击未放置项重新绑定。
          </div>
        )}
      </div>
    </aside>
  );
}
