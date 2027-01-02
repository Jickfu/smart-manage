import { useId, useState, type DragEvent, type MouseEvent, type KeyboardEvent } from 'react';
import { Button, Form } from 'antd';
import { EditSectionCollapse } from '@/domain/common/page/edit/EditSectionCollapse';
import { editSectionItem } from '@/domain/common/page/edit/editPageSection';
import { StandardBillStatus } from '@/domain/common/bill/billStatus';
import { billAttachmentSections, billSections } from '../billRuntime/billSections';
import { numberingExample } from '../billRuntime/numbering';
import { BillCommandBar } from '../billRuntime/BillCommandBar';
import { commandLabel } from '../billRuntime/commandButtons';
import type { BillDefinition, BillControl } from '../billRuntime/types';
import {
  attachmentArea,
  containers,
  systemArea,
  toolbarArea,
  type DesignIndex,
  type Placement,
  type Side,
} from './model';

interface CanvasProps {
  definition: BillDefinition;
  index: DesignIndex;
  selected: string;
  drag?: Placement;
  onDrag: (action?: Placement) => void;
  onPlace: (action: Placement, target: string, side: Side) => void;
  onSelect: (id: string) => void;
}

export default function Canvas({
  definition,
  index,
  selected,
  drag,
  onDrag,
  onPlace,
  onSelect,
}: CanvasProps) {
  const formId = useId();
  const [over, setOver] = useState<{ id: string; side: Side }>();
  const container =
    drag?.kind === 'create'
      ? Object.hasOwn(containers, drag.tool)
      : drag?.kind === 'move'
        ? index.controls.get(drag.id)?.type !== 'Field'
        : drag && index.entities.has(drag.id);
  function position(event: DragEvent<HTMLElement>, node: BillControl): Side {
    if (node.id === definition.layout.id) return 'inside';
    const horizontal = node.type === 'Field' || index.parents.get(node.id)?.direction === 'row';
    const rect = event.currentTarget.getBoundingClientRect();
    const ratio = horizontal
      ? (event.clientX - rect.left) / rect.width
      : (event.clientY - rect.top) / rect.height;
    if (node.type === 'Field') return ratio < 0.5 ? 'before' : 'after';
    if (!container) return 'inside';
    if ((node.type === 'Flex' || node.type === 'Card') && ratio > 0.15 && ratio < 0.85)
      return 'inside';
    return ratio < 0.5 ? 'before' : 'after';
  }
  function selectable(id: string) {
    return {
      'data-control': id,
      'data-selected': id === selected,
      tabIndex: 0,
      onClick: (event: MouseEvent) => {
        event.preventDefault();
        event.stopPropagation();
        onSelect(id);
      },
      onKeyDown: (event: KeyboardEvent) => {
        if (event.key !== 'Enter' && event.key !== ' ') return;
        event.preventDefault();
        event.stopPropagation();
        onSelect(id);
      },
    };
  }
  function interactions(node: BillControl) {
    return {
      ...selectable(node.id),
      className:
        node.type === 'Field'
          ? 'sm-bd-field'
          : node.type === 'FieldPanel'
            ? 'sm-bd-block'
            : 'sm-bd-container',
      'data-empty': node.type !== 'Field' && !node.children?.length,
      'data-hint':
        node.type === 'FieldPanel'
          ? '选择字段布局面板后添加字段'
          : node.type === 'EntryTable'
            ? '选择分录后添加列'
            : '选择容器后添加控件',
      'data-drop': drag && over?.id === node.id ? over.side : undefined,
      'data-horizontal': node.type === 'Field' || index.parents.get(node.id)?.direction === 'row',
      draggable: node.id !== definition.layout.id,
      onDragStart: (event: DragEvent) => {
        event.stopPropagation();
        if (node.id === definition.layout.id) return;
        event.dataTransfer.effectAllowed = 'move';
        event.dataTransfer.setData('text/plain', '');
        onDrag({ kind: 'move', id: node.id });
      },
      onDragEnd: () => {
        onDrag();
        setOver(undefined);
      },
      onDragOver: (event: DragEvent<HTMLElement>) => {
        // 把容器拖到字段上时，交给字段所在面板处理前后插入。
        if (container && node.type === 'Field') return;
        event.stopPropagation();
        if (!drag) return;
        event.preventDefault();
        const side = position(event, node);
        if (over?.id !== node.id || over.side !== side) setOver({ id: node.id, side });
      },
      onDragLeave: (event: DragEvent<HTMLElement>) => {
        if (
          over?.id === node.id &&
          (!(event.relatedTarget instanceof Node) ||
            !event.currentTarget.contains(event.relatedTarget))
        )
          setOver(undefined);
      },
      onDrop: (event: DragEvent<HTMLElement>) => {
        if (container && node.type === 'Field') return;
        event.stopPropagation();
        event.preventDefault();
        if (drag) onPlace(drag, node.id, position(event, node));
        setOver(undefined);
        onDrag();
      },
    };
  }
  const sections = billSections(
    definition,
    StandardBillStatus.SAVED,
    undefined,
    interactions,
    (key) => ({ ...selectable(systemArea + ':' + key), className: 'sm-bd-system-field' }),
  );
  sections.push(...billAttachmentSections(definition, { preview: true }));
  const number = numberingExample(definition.numbering);
  return (
    <div className="sm-bd-canvas">
      <BillCommandBar {...selectable(toolbarArea)}>
        {Array.from(index.toolbar, ([id, item]) => (
          <Button
            type={item.operation === 'validate' ? 'default' : 'primary'}
            key={id}
            {...selectable(id)}
          >
            {commandLabel(item.command) ?? item.name}
          </Button>
        ))}
      </BillCommandBar>
      <Form
        key={number}
        initialValues={{ number }}
        name={'canvas-' + formId}
        className="sm-edit-form"
        variant="underlined"
        layout="vertical"
        onFocusCapture={(event) => {
          // 设计画布的字段只用于选中、定位和拖动，不进入业务输入。
          if (event.target.matches('input, textarea, [role="combobox"]')) event.target.blur();
        }}
      >
        <EditSectionCollapse
          activeKeys={sections.map((section) => section.key)}
          items={sections.map((section) => {
            const id =
              section.key === 'attachments'
                ? attachmentArea
                : section.key === 'header'
                  ? systemArea
                  : section.key.startsWith('card-')
                    ? section.key.slice(5)
                    : definition.layout.id;
            const item = editSectionItem(section, id !== attachmentArea);
            return {
              ...item,
              label: (
                <span className="sm-bd-section-title" {...selectable(id)}>
                  {section.label}
                </span>
              ),
              children:
                id === attachmentArea ? (
                  <div {...selectable(id)}>{item.children}</div>
                ) : (
                  item.children
                ),
            };
          })}
        />
      </Form>
    </div>
  );
}
