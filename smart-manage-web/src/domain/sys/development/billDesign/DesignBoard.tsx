import { Activity, useEffect, useMemo, useRef, useState } from 'react';
import { Button, Dropdown, Space } from 'antd';
import MoreOutlined from '@ant-design/icons/MoreOutlined';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import {
  copyFieldControl,
  documentArea,
  attachmentArea,
  systemArea,
  systemFields,
  toolbarArea,
  deleteUnbound,
  designIndex,
  place,
  removeControl,
  type Placement,
  type Side,
} from './model';
import { edit, type Editor } from './history';
import { changeField } from './fieldChange';
import type { BillDefinition, BillField } from '../billRuntime/types';
import type { DesignCatalog } from './types';
import Toolbox from './Toolbox';
import Canvas from './Canvas';
import BatchFieldSettings from './BatchFieldSettings';
import LayoutDialog from './LayoutDialog';
import { canArrange, unwrapLayout } from './arrangeLayout';
import Properties from './Properties';
import DesignSettings, { type SettingsTab } from './DesignSettings';

import DesignerWorkspace from './DesignerWorkspace';
import ListDesigner from './ListDesigner';
import LookupDesigner from './LookupDesigner';
import ChangeRequest, { type ChangeTarget } from './evolution/ChangeRequest';

interface Props {
  bindingId?: string;
  clearBinding?: () => void;
  toolbox: string;
  onToolboxChange: (tab: string) => void;
  view: 'form' | 'list' | 'lookup';
  editor: Editor;
  catalog: DesignCatalog;
  onEdit: (updated: Editor) => void;
  allowChanges?: boolean;
  canFill?: boolean;
}

export default function DesignBoard({
  editor,
  catalog,
  onEdit,
  view,
  toolbox,
  onToolboxChange,
  bindingId,
  clearBinding,
  allowChanges,
  canFill,
}: Props) {
  const { definition } = editor;
  const confirm = useOperationConfirm();
  const feedback = useOperationFeedback();
  const index = useMemo(() => designIndex(definition), [definition]);
  // 停用、删除或调整显示位置后，原按钮可能已经移出编辑工具栏。
  const selected =
    editor.selected.startsWith(toolbarArea + ':') && !index.toolbar.has(editor.selected)
      ? toolbarArea
      : editor.selected;
  const node = index.controls.get(selected) ?? definition.layout;
  const parent = index.parents.get(node.id);
  const siblings = parent?.children ?? [];
  const position = siblings.indexOf(node);
  // 列表首次打开才挂载。离开后仅隐藏，以保留列定位及搜索状态。
  const [visitedList, setVisitedList] = useState(false);
  if (view === 'list' && !visitedList) setVisitedList(true);
  const [localSettings, setSettings] = useState<SettingsTab>();
  const focus = bindingId
    ? definition.plugins.find((binding) => binding.id === bindingId)
    : undefined;
  // 历史清单链接到当前设计。按绑定 ID 定位，不允许按相同注册键错选另一个事件。
  const commandFocus = bindingId?.startsWith('command:')
    ? bindingId.slice('command:'.length)
    : undefined;
  const settings = commandFocus
    ? 'commands'
    : focus
      ? focus.event.startsWith('form.')
        ? 'plugins'
        : focus.event.startsWith('list.')
          ? 'listPlugins'
          : 'operations'
      : localSettings;
  function closeSettings() {
    clearBinding?.();
    setSettings(undefined);
  }
  const [batch, setBatch] = useState(false);
  const [arranging, setArranging] = useState(false);
  const [target, setTarget] = useState<ChangeTarget>();
  const [drag, setDrag] = useState<Placement>();
  const board = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (view !== 'form') return;
    const target = Array.from(
      board.current?.querySelectorAll<HTMLElement>('[data-control]') ?? [],
    ).find((item) => item.dataset.control === selected);
    target?.scrollIntoView?.({ block: 'nearest', inline: 'nearest' });
    board.current
      ?.querySelector('.sm-bd-path button:last-child')
      ?.scrollIntoView?.({ block: 'nearest', inline: 'nearest' });
  }, [selected, view]);
  function select(id: string) {
    onEdit({ ...editor, selected: id, mergeKey: undefined });
  }
  function insert(action: Placement, target?: string, side?: Side) {
    const changed = place(definition, action, target ?? selected, side);
    if (typeof changed === 'string') feedback.warning(changed);
    else onEdit(edit(editor, changed));
  }
  function fieldCommand(key: string) {
    if (key === 'unwrap') {
      const next = unwrapLayout(definition, selected);
      if (next)
        void confirm({
          type: 'warning',
          title: '解除容器？',
          description:
            '保留其中的控件并移到上一级，移除“' + index.caption(node) + '”及其布局设置。',
          confirmText: '解除容器',
          onConfirm: () => onEdit(edit(editor, next)),
        });
      return;
    }
    if (key === 'batch') {
      setBatch(true);
      return;
    }
    const changed = copyFieldControl(definition, selected);
    if (typeof changed === 'string') feedback.warning(changed);
    else onEdit(edit(editor, changed));
  }
  function change(mutate: (next: BillDefinition) => void, merge?: string) {
    const next = structuredClone(definition);
    mutate(next);
    onEdit(edit(editor, { definition: next, selected }, merge && selected + ':' + merge));
  }
  function updateField(patch: Partial<BillField>, merge?: string) {
    const updated = changeField(definition, node.id, patch, catalog);
    if (typeof updated === 'string') {
      feedback.warning(updated);
      return;
    }
    const { reset, ...next } = updated;
    const updatedEditor = edit(editor, next, merge && selected + ':' + merge);
    if ((editor.fills?.length ?? 0) > (updatedEditor.fills?.length ?? 0))
      reset.push('存量回填配置');
    const apply = () => onEdit(updatedEditor);
    if (reset.length) {
      const objectChanged = 'objectRef' in patch || 'target' in patch || 'category' in patch;
      void confirm({
        type: 'warning',
        title: objectChanged ? '更改引用对象？' : '更改字段类型？',
        description: '更改后将移除' + reset.join('、') + '，可通过撤销恢复。',
        confirmText: objectChanged ? '更改对象' : '更改类型',
        onConfirm: apply,
      });
    } else apply();
  }
  function erase(id: string, name: string) {
    const next = deleteUnbound(definition, id, editor.installed);
    if (typeof next === 'string') {
      feedback.warning(next);
      return;
    }
    void confirm({
      type: 'delete',
      title: '删除实体定义？',
      description: '将从草稿移除“' + name + '”及其下属字段。已发布的表和列不会被删除。',
      onConfirm: () => onEdit(edit(editor, next)),
    });
  }
  function remove() {
    const removed = removeControl(definition, node.id);
    if (!removed) return;
    const apply = () => onEdit(edit(editor, removed));
    if (node.children?.length) {
      void confirm({
        type: 'warning',
        title: '移除容器？',
        description:
          '“' + index.caption(node) + '”及其中的控件将移出布局，业务字段仍可从实体面板重新添加。',
        confirmText: '移除',
        onConfirm: apply,
      });
    } else apply();
  }
  const selectionPath = [node];
  for (let ancestor = parent; ancestor; ancestor = index.parents.get(ancestor.id))
    selectionPath.unshift(ancestor);
  const path = [{ id: documentArea, title: definition.name }];
  if (index.controls.has(selected))
    path.push(...selectionPath.map((item) => ({ id: item.id, title: index.caption(item) })));
  if (selected.startsWith(toolbarArea)) {
    path.push({ id: toolbarArea, title: '操作栏' });
    const button = index.toolbar.get(selected);
    if (button) path.push({ id: selected, title: button.name });
  }
  if (selected === attachmentArea && definition.attachments)
    path.push({ id: attachmentArea, title: definition.attachments.title || '附件' });
  if (selected === systemArea || selected.startsWith(systemArea + ':')) {
    path.push({ id: systemArea, title: '系统信息' });
    if (selected !== systemArea)
      path.push({
        id: selected,
        title:
          systemFields(definition).find((item) => systemArea + ':' + item.key === selected)?.name ??
          '系统字段',
      });
  }
  return (
    <>
      <Activity mode={view === 'form' ? 'visible' : 'hidden'}>
        <DesignerWorkspace
          left={
            <Toolbox
              preferredTab={toolbox}
              onTabChange={onToolboxChange}
              installed={editor.installed}
              definition={definition}
              index={index}
              selected={selected}
              onSelect={select}
              onPlace={insert}
              onDrag={setDrag}
              onErase={erase}
            />
          }
          right={
            <Properties
              selected={selected}
              definition={definition}
              installed={editor.installed}
              catalog={catalog}
              index={index}
              node={node}
              change={change}
              updateField={updateField}
              requestChange={allowChanges ? setTarget : undefined}
              onFinishInput={() => {
                if (editor.mergeKey) select(selected);
              }}
              onActions={setSettings}
            />
          }
        >
          <section
            ref={board}
            className="sm-bd-middle"
            aria-label={definition.masterData ? '资料布局' : '单据布局'}
          >
            <div className="sm-bd-canvas-tools">
              <Space size={0}>
                <Button
                  type="text"
                  disabled={position < 1}
                  onClick={() =>
                    insert({ kind: 'move', id: node.id }, siblings[position - 1]!.id, 'before')
                  }
                >
                  前移
                </Button>
                <Button
                  type="text"
                  disabled={position < 0 || position === siblings.length - 1}
                  onClick={() =>
                    insert({ kind: 'move', id: node.id }, siblings[position + 1]!.id, 'after')
                  }
                >
                  后移
                </Button>
                <Button
                  type="text"
                  disabled={!canArrange(index, selected)}
                  onClick={() => setArranging(true)}
                >
                  调整布局
                </Button>
                <Button type="text" danger disabled={!parent} onClick={remove}>
                  移除控件
                </Button>
                <Dropdown
                  trigger={['click']}
                  menu={{
                    items: [
                      { key: 'copy', label: '复制控件', disabled: node.type !== 'Field' },
                      {
                        key: 'unwrap',
                        label: '解除容器',
                        disabled:
                          !parent ||
                          !node.children?.length ||
                          (node.type !== 'Flex' && node.type !== 'Card'),
                      },
                      {
                        key: 'batch',
                        label: '批量设置',
                        disabled: !Array.from(index.bindings.values()).some(
                          (item) => item.type === 'Field',
                        ),
                      },
                    ],
                    onClick: ({ key }) => fieldCommand(key),
                  }}
                >
                  <Button
                    type="text"
                    aria-label="更多控件操作"
                    title="更多控件操作"
                    icon={<MoreOutlined />}
                  />
                </Dropdown>
              </Space>
              <Space size={0}>
                <Button type="link" onClick={() => setSettings('operations')}>
                  操作
                </Button>
                <Button type="link" onClick={() => setSettings('plugins')}>
                  编辑界面插件
                </Button>
              </Space>
            </div>
            <Canvas
              definition={definition}
              index={index}
              selected={selected}
              onSelect={select}
              drag={drag}
              onDrag={setDrag}
              onPlace={insert}
            />
            <div className="sm-bd-path">
              {path.map((item) => (
                <button key={item.id} type="button" onClick={() => select(item.id)}>
                  {item.title}
                </button>
              ))}
            </div>
          </section>
        </DesignerWorkspace>
      </Activity>
      {view === 'lookup' && definition.masterData && (
        <LookupDesigner
          definition={definition}
          onChange={(ids) =>
            change((next) => {
              next.masterData!.lookupFields = ids;
            })
          }
        />
      )}
      {visitedList && (
        <Activity mode={view === 'list' ? 'visible' : 'hidden'}>
          <ListDesigner
            definition={definition}
            catalog={catalog}
            installed={editor.installed}
            onChange={(updated) => onEdit(edit(editor, { definition: updated, selected }))}
            onSettings={setSettings}
          />
        </Activity>
      )}
      {target && allowChanges && editor.installed && (
        <ChangeRequest
          {...target}
          definition={definition}
          installed={editor.installed}
          fills={editor.fills}
          canFill={!!canFill}
          close={() => setTarget(undefined)}
          apply={(next, fills) => {
            onEdit(edit(editor, { definition: next, selected, fills }));
            setTarget(undefined);
          }}
        />
      )}
      {arranging && (
        <LayoutDialog
          definition={definition}
          index={index}
          selected={selected}
          onClose={() => setArranging(false)}
          onApply={(result) => {
            onEdit(edit(editor, result));
            setArranging(false);
          }}
        />
      )}
      {batch && (
        <BatchFieldSettings
          definition={definition}
          selected={selected}
          index={index}
          onClose={() => setBatch(false)}
          onApply={(updated) => {
            onEdit(edit(editor, { definition: updated, selected }));
            setBatch(false);
          }}
        />
      )}
      {settings && (
        <DesignSettings
          definition={definition}
          catalog={catalog}
          initialTab={settings}
          focus={focus}
          commandFocus={commandFocus ?? index.toolbar.get(selected)?.command?.id}
          onClose={closeSettings}
          onApply={(updated) => {
            onEdit(edit(editor, { definition: updated, selected }));
            closeSettings();
          }}
        />
      )}
    </>
  );
}
