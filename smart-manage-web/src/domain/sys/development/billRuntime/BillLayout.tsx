import { BillEventContext, type BillControlEvent } from './billEventContext';
import { useContext, useState, type Key, type HTMLAttributes } from 'react';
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
import { formValuesFor } from './billValues';
import type { BillControl, BillDefinition, BillEntity, BillField, BillVersion } from './types';
import './billLayout.css';

/** 设计态只提供节点选择和拖放属性，不参与运行页数据处理。 */
export type BillDecoration = (node: BillControl) => HTMLAttributes<HTMLElement>;

interface LayoutProps {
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
  editable,
  published,
  decorate,
  cardTitle,
}: TableProps) {
  const form = Form.useFormInstance();
  const [selected, setSelected] = useState<Key[]>([]);
  const notify = useContext(BillEventContext);
  // 批量操作先检查所有行，任一行被取消时不改动其余行。删除后使用删除前的字段快照。
  function perform(
    stage: 'AddRow' | 'CopyRow' | 'DeleteRow' | 'MoveRow',
    items: Omit<BillControlEvent, 'event'>[],
    apply: () => void,
  ) {
    if (
      !items.every((item) =>
        notify({ ...item, triggerId: entity.id, event: 'form.before' + stage }),
      )
    )
      return;
    apply();
    for (const item of items) {
      notify({
        ...item,
        rowIndex: item.targetIndex ?? item.rowIndex,
        triggerId: entity.id,
        event: 'form.after' + stage,
      });
    }
  }
  function move(offset: number) {
    if (current === undefined) return;
    perform('MoveRow', [{ rowIndex: current, targetIndex: current + offset }], () =>
      operations.move(current, current + offset),
    );
  }
  // 序号会因移动或删除而改变，选择始终跟随 Form.List 的稳定行键。
  const selectedRows = rows.filter((row) => selected.includes(row.key));
  // 删除已有行会一并删除受限字段。未保存的新行仍可撤销。
  const deleteBlocked =
    entity.fields.some((field) => field.access) &&
    selectedRows.some((row) => form.getFieldValue(['entries', entity.key, row.name, 'id']));
  const current = selectedRows.length === 1 ? selectedRows[0]!.name : undefined;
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
      {(editable || cardTitle !== (control.title || entity.name)) && (
        <div className="sm-bill-panel-header">
          {cardTitle !== (control.title || entity.name) && panelTitle(control, entity.name)}
          {editable && (
            <EditSectionActions>
              <div className="sm-bill-entry-actions" inert={Boolean(decorate)}>
                <EditSectionActionButton
                  disabled={rows.length >= 100}
                  onClick={() =>
                    perform('AddRow', [{ rowIndex: rows.length }], () =>
                      operations.add({
                        id: undefined,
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
                <EditSectionActionButton
                  disabled={!selectedRows.length || rows.length + selectedRows.length > 100}
                  onClick={() => {
                    // 先按现有顺序读出快照，再统一追加到最后一个选中行之后。不能复制行主键。
                    const defaults = formValuesFor(
                      entity,
                      undefined,
                      form.getFieldValue('bizDate'),
                      definition,
                    );
                    const copies = selectedRows.map((row) => {
                      const values = form.getFieldValue([
                        'entries',
                        entity.key,
                        row.name,
                        'values',
                      ]) as Record<string, unknown>;
                      return Object.fromEntries(
                        entity.fields.map((field) => {
                          const state = fieldState(field, entity, values);
                          const source = state.hidden || state.readOnly ? defaults : values;
                          return [field.key, structuredClone(source[field.key])];
                        }),
                      );
                    });
                    const after = selectedRows.at(-1)!.name + 1;
                    perform(
                      'CopyRow',
                      selectedRows.map((row, offset) => ({
                        rowIndex: row.name,
                        targetIndex: after + offset,
                      })),
                      () =>
                        copies.forEach((values, offset) =>
                          operations.add({ id: undefined, values }, after + offset),
                        ),
                    );
                  }}
                >
                  复制
                </EditSectionActionButton>
                <EditSectionActionButton
                  disabled={current === undefined || current === 0}
                  onClick={() => {
                    move(-1);
                  }}
                >
                  上移
                </EditSectionActionButton>
                <EditSectionActionButton
                  disabled={current === undefined || current === rows.length - 1}
                  onClick={() => {
                    move(1);
                  }}
                >
                  下移
                </EditSectionActionButton>
                <EditSectionActionButton
                  danger
                  disabled={!selectedRows.length || deleteBlocked}
                  title={deleteBlocked ? '行内包含无权修改的字段，不能删除已有行' : undefined}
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
      {rows.map((row) => (
        <Form.Item key={row.key} name={[row.name, 'id']} hidden>
          <Input />
        </Form.Item>
      ))}
      <EditableDetailTable
        editable={editable}
        rowKey="key"
        columns={columns}
        dataSource={rows}
        selectedRowKeys={selected}
        onSelectedRowKeysChange={setSelected}
      />
    </>
  );
}

export function BillLayout({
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
