import { BillEventContext, type BillControlEvent } from './billEventContext';
import { useContext, useLayoutEffect, useState, type Key, type HTMLAttributes } from 'react';
import { Form, Input } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import type { FormListFieldData, FormListOperation } from 'antd/es/form';
import {
  EditableDetailTable,
  RequiredDetailColumnTitle,
} from '@/domain/common/component/EditableDetailTable';
import { EditSectionActionButton } from '@/domain/common/page/edit/EditSectionActionButton';
import { EditSectionActions } from '@/domain/common/page/edit/EditSectionCollapse';
import { FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import { BillFieldItem, FieldTitle } from './BillFieldItem';
import { controlLayout, controlTitle } from './controlAppearance';
import { fieldState } from './fieldRules';
import { fieldRuleState } from './businessRules';
import { generateUUID } from '@/utils';
import { formValuesFor } from './billValues';
import { useEntryLinks } from './useEntryLinks';
import type { BillControl, BillDefinition, BillEntity, BillField, BillVersion } from './types';
import './billLayout.css';

/** 设计态只提供节点选择和拖放属性，不参与运行页数据处理。 */
export type BillDecoration = (node: BillControl) => HTMLAttributes<HTMLElement>;

interface LayoutProps {
  entryLists: Map<string, FormListOperation>;
  definition: BillDefinition;
  decorate?: BillDecoration;
  cardTitle?: string | null;
  editable: boolean;
  published?: BillVersion;
}

interface TableProps extends LayoutProps {
  entity: BillEntity;
  control: BillControl;
  rows: FormListFieldData[];
  operations: FormListOperation;
}

function panelTitle(control: BillControl, title?: string) {
  return (
    <span className="sm-bill-control-title" {...controlTitle(control)}>
      {control.title || title}
    </span>
  );
}

function boundFields(entity: BillEntity, control: BillControl) {
  const fields = new Map<string, BillField>(entity.fields.map((field) => [field.id, field]));
  return (control.children ?? []).flatMap((child) => {
    const field = child.fieldId && fields.get(child.fieldId);
    return field && field.access !== 'HIDDEN' ? [{ field, child }] : [];
  });
}

function EntryTable({
  definition,
  entity,
  control,
  rows,
  operations,
  entryLists,
  editable,
  published,
  decorate,
  cardTitle,
}: TableProps) {
  const form = Form.useFormInstance();
  const [selected, setSelected] = useState<Key[]>([]);
  const links = useEntryLinks(definition, entity, rows);
  const notify = useContext(BillEventContext);
  useLayoutEffect(() => {
    if (!entity.parentEntryId) return;
    entryLists.set(entity.id, operations);
    return () => {
      entryLists.delete(entity.id);
    };
  }, [entity, entryLists, operations]);
  // 批量操作先检查所有行，任一行被取消时不改动其余行。删除后使用删除前的字段快照。
  function perform(
    stage: 'AddRow' | 'CopyRow' | 'DeleteRow' | 'MoveRow',
    items: Omit<BillControlEvent, 'event'>[],
    apply: () => void,
  ) {
    if (
      !items.every((item) =>
        notify({ ...item, triggerId: item.triggerId ?? entity.id, event: 'form.before' + stage }),
      )
    )
      return;
    apply();
    for (const item of items) {
      notify({
        ...item,
        rowIndex: item.targetIndex ?? item.rowIndex,
        triggerId: item.triggerId ?? entity.id,
        event: 'form.after' + stage,
      });
    }
  }
  function move(offset: number) {
    if (current === undefined) return;
    const targetIndex = links.visible[position + offset]?.name;
    if (targetIndex === undefined) return;
    perform('MoveRow', [{ rowIndex: current, targetIndex }], () =>
      operations.move(current, targetIndex),
    );
  }
  // 序号会因移动或删除而改变，选择始终跟随 Form.List 的稳定行键。
  const selectedRows = links.visible.filter((row) => selected.includes(row.key));
  // 删除已有行会一并删除受限字段。未保存的新行仍可撤销。
  const deleteBlocked =
    entity.fields.some((field) => field.access) &&
    selectedRows.some((row) => form.getFieldValue(['entries', entity.key, row.name, 'id']));
  const childRows = links.childrenOf(selectedRows).filter(({ matches }) => matches.length);
  const childBlocked = childRows.length > 0;
  const copyBlocked = !selectedRows.length || rows.length + selectedRows.length > 100;
  const childFull = childRows.some(({ length, matches }) => length + matches.length > 100);

  function copy(withChildren: boolean) {
    const entries = form.getFieldValue('entries');
    const head = form.getFieldValue('values') ?? {};
    const date = form.getFieldValue('bizDate');
    // 只取允许复制的业务字段，不沿用原行 ID、上下游关系和历史信息。
    function copyValues(section: BillEntity, rowIndex: number) {
      const defaults = formValuesFor(section, undefined, date, definition);
      const values = entries[section.key][rowIndex].values ?? {};
      return Object.fromEntries(
        section.fields.map((field) => {
          const state =
            fieldRuleState(definition, field)?.(head, values, entries) ??
            fieldState(field, section, values);
          const source = state.hidden || state.readOnly ? defaults : values;
          return [field.key, structuredClone(source[field.key])];
        }),
      );
    }
    const after = selectedRows.at(-1)!.name + 1;
    const copies = selectedRows.map((row) => ({
      id: undefined,
      ...links.links(),
      values: copyValues(entity, row.name),
    }));
    const additions = selectedRows.map((row, offset) => ({
      event: { triggerId: entity.id, rowIndex: row.name, targetIndex: after + offset },
      add: () => operations.add(copies[offset], after + offset),
    }));
    if (withChildren) {
      for (const { child, matches, length } of childRows) {
        const list = entryLists.get(child.id);
        if (!list) return;
        matches.forEach(({ rowIndex, parentOffset }, offset) => {
          const plan = {
            clientKey: generateUUID(),
            parentRowKey: copies[parentOffset]!.clientKey,
            values: copyValues(child, rowIndex),
          };
          additions.push({
            event: { triggerId: child.id, rowIndex, targetIndex: length + offset },
            add: () => list.add(plan),
          });
        });
      }
    }
    // 快照和前置检查覆盖全部父子行，任一行取消时不新增整批中的任何行。
    perform(
      'CopyRow',
      additions.map(({ event }) => event),
      () => {
        for (const addition of additions) addition.add();
      },
    );
  }

  const current = selectedRows.length === 1 ? selectedRows[0]!.name : undefined;
  const position = links.visible.findIndex((row) => row.name === current);
  const columns: ColumnsType<FormListFieldData> = boundFields(entity, control).map(
    ({ field, child }) => {
      const title = <FieldTitle field={field} control={child} />;
      return {
        key: field.id,
        onHeaderCell: decorate ? () => decorate(child) : undefined,
        title:
          field.required && !field.access ? (
            <RequiredDetailColumnTitle>{title}</RequiredDetailColumnTitle>
          ) : (
            title
          ),
        width: child.width ?? 180,
        render: (_value, row) => (
          <BillFieldItem
            definition={definition}
            control={child}
            field={field}
            entity={entity}
            design={Boolean(decorate)}
            rowIndex={row.name}
            editable={editable}
            published={published}
          />
        ),
      };
    },
  );
  return (
    <>
      {links.selector}
      {(editable || cardTitle !== (control.title || entity.name)) && (
        <div className="sm-bill-panel-header">
          {cardTitle !== (control.title || entity.name) && panelTitle(control, entity.name)}
          {editable && (
            <EditSectionActions>
              <div className="sm-bill-entry-actions" inert={Boolean(decorate)}>
                <EditSectionActionButton
                  disabled={!links.canAdd || rows.length >= 100}
                  onClick={() =>
                    perform('AddRow', [{ rowIndex: rows.length }], () =>
                      operations.add({
                        id: undefined,
                        ...links.links(),
                        values: formValuesFor(
                          entity,
                          undefined,
                          form.getFieldValue('bizDate'),
                          definition,
                        ),
                      }),
                    )
                  }
                >
                  新增
                </EditSectionActionButton>
                <EditSectionActionButton disabled={copyBlocked} onClick={() => copy(false)}>
                  {links.hasChildren ? '仅复制父行' : '复制'}
                </EditSectionActionButton>
                {links.hasChildren && (
                  <EditSectionActionButton
                    disabled={copyBlocked || !childBlocked || childFull}
                    title={childFull ? '复制后子分录将超过 100 行' : undefined}
                    onClick={() => copy(true)}
                  >
                    连同子行复制
                  </EditSectionActionButton>
                )}
                <EditSectionActionButton
                  disabled={current === undefined || position === 0}
                  onClick={() => {
                    move(-1);
                  }}
                >
                  上移
                </EditSectionActionButton>
                <EditSectionActionButton
                  disabled={current === undefined || position === links.visible.length - 1}
                  onClick={() => {
                    move(1);
                  }}
                >
                  下移
                </EditSectionActionButton>
                <EditSectionActionButton
                  danger
                  disabled={!selectedRows.length || deleteBlocked || childBlocked}
                  title={
                    childBlocked
                      ? '请先移除该行下的子分录'
                      : deleteBlocked
                        ? '行内包含无权修改的字段，不能删除已有行'
                        : undefined
                  }
                  onClick={() => {
                    perform(
                      'DeleteRow',
                      selectedRows.map((row) => ({
                        rowIndex: row.name,
                        snapshot: form.getFieldValue(['entries', entity.key, row.name, 'values']),
                      })),
                      () => {
                        operations.remove(selectedRows.map((row) => row.name));
                        setSelected([]);
                      },
                    );
                  }}
                >
                  删除
                </EditSectionActionButton>
              </div>
            </EditSectionActions>
          )}
        </div>
      )}
      {/* validateFields 只返回注册过的字段；随行注册原有分录 ID，保证移动后仍能更新同一分录。 */}
      {rows.flatMap((row) =>
        (links.related ? ['id', 'clientKey', 'parentRowId', 'parentRowKey'] : ['id']).map(
          (name) => (
            <Form.Item key={String(row.key) + name} name={[row.name, name]} hidden>
              <Input />
            </Form.Item>
          ),
        ),
      )}
      <EditableDetailTable
        editable={editable}
        rowKey="key"
        columns={columns}
        dataSource={rows}
        onRow={(row) => ({
          onClick: () => links.activate(row),
          hidden: links.parent && !links.visible.includes(row) ? true : undefined,
        })}
        selectedRowKeys={selectedRows.map((row) => row.key)}
        onSelectedRowKeysChange={(keys) =>
          setSelected(links.visible.filter((row) => keys.includes(row.key)).map((row) => row.key))
        }
      />
    </>
  );
}

export function BillLayout({
  entryLists,
  control,
  definition,
  editable,
  published,
  decorate,
  cardTitle,
}: LayoutProps & { control: BillControl }) {
  const attrs = decorate?.(control);
  const container = {
    ...controlLayout(control),
    ...attrs,
    className: ['sm-bill-control', attrs?.className].filter(Boolean).join(' '),
  };
  if (control.type === 'Flex' || control.type === 'Card')
    return (
      <div {...container}>
        {(control.children ?? []).map((child) => (
          <BillLayout
            key={child.id}
            entryLists={entryLists}
            // 单子伸缩容器只调整布局，不能让同名面板再次输出卡片标题。
            cardTitle={
              control.type === 'Card'
                ? control.title
                : control.children?.length === 1
                  ? cardTitle
                  : undefined
            }
            decorate={decorate}
            control={child}
            definition={definition}
            editable={editable}
            published={published}
          />
        ))}
      </div>
    );
  if (control.type === 'FieldPanel')
    return (
      <div {...container}>
        {control.title && control.title !== cardTitle && (
          <div className="sm-bill-panel-header">{panelTitle(control)}</div>
        )}
        <FormFieldGrid maxColumns={control.maxColumns ?? undefined}>
          {boundFields(definition.entities[0]!, control).map(({ field, child }) => (
            <BillFieldItem
              definition={definition}
              key={child.id}
              design={Boolean(decorate)}
              cellProps={decorate?.(child)}
              field={field}
              entity={definition.entities[0]!}
              control={child}
              editable={editable}
              published={published}
            />
          ))}
        </FormFieldGrid>
      </div>
    );
  const entity = definition.entities.find((item) => item.id === control.entityId);
  if (control.type !== 'EntryTable' || !entity) return null;
  return (
    <div {...container}>
      <Form.List name={['entries', entity.key]}>
        {(rows, operations) => (
          <EntryTable
            {...{
              rows,
              operations,
              entryLists,
              control,
              entity,
              definition,
              editable,
              published,
              decorate,
              cardTitle,
            }}
          />
        )}
      </Form.List>
    </div>
  );
}
