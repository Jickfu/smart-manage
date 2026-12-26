import { useState, type Key } from 'react';
import { Button, Checkbox, Input, Select } from 'antd';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import AppModal from '@/domain/common/component/AppModal';
import {
  EditableDetailTable,
  RequiredDetailColumnTitle,
} from '@/domain/common/component/EditableDetailTable';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { availableFields } from './model';
import type { Business, Variable } from './types';

interface Props {
  variables: Variable[];
  participantKeys: ReadonlySet<string>;
  business?: Business;
  disabled: boolean;
  onChange: (next: Variable[]) => void;
}

type Row = Variable & { position: number };

const types = [
  { label: '文本', value: 'TEXT' },
  { label: '数值', value: 'NUMBER' },
];

export function VariableTable({ variables, participantKeys, business, disabled, onChange }: Props) {
  const confirm = useOperationConfirm();
  const administrator = useUserStore(selectIsAdministrator);
  const [expanded, setExpanded] = useState(false);
  const [selection, setSelection] = useState<{ source: Variable[]; keys: Key[] }>();
  // 编码可编辑且允许空草稿。仅当前变量集合的行号可参与删除，撤销和版本载入后清除旧选择。
  const selected = selection?.source === variables ? selection.keys : [];
  const sources = availableFields(business);

  function change(position: number, patch: Partial<Variable>) {
    // 改名为已有人员引用的编码时，原来的通知许可也必须一并撤下。
    if (patch.key && participantKeys.has(patch.key)) patch = { ...patch, allowNotice: undefined };
    const next = variables.map((item, index) =>
      index === position ? { ...item, ...patch } : item,
    );
    setSelection({ source: next, keys: selected });
    onChange(next);
  }

  function remove() {
    if (disabled || !selected.length) return;
    void confirm({
      type: 'delete',
      title: '删除流程变量？',
      description:
        '将删除选中的 ' +
        selected.length +
        ' 个变量，请检查节点、消息模板、脚本和分支规则中的引用。',
      onConfirm: () => {
        setSelection(undefined);
        onChange(variables.filter((_, index) => !selected.includes(index)));
      },
    });
  }

  function renderTable(inDialog: boolean) {
    return (
      <div className="sm-wf-variable-list">
        <div className="sm-wf-variable-commands">
          {!disabled && (
            <>
              <Button
                type="link"
                onClick={() => {
                  setSelection(undefined);
                  onChange([...variables, { key: '', name: '', type: 'TEXT' }]);
                }}
              >
                新增变量
              </Button>
              <Button type="link" danger disabled={!selected.length} onClick={remove}>
                删除
              </Button>
            </>
          )}
          {!inDialog && (
            <Button type="link" disabled={false} onClick={() => setExpanded(true)}>
              展开表格
            </Button>
          )}
          <span>共 {variables.length} 条</span>
        </div>
        <EditableDetailTable<Row>
          rowKey="position"
          dataSource={variables.map((variable, position) => ({ ...variable, position }))}
          editable={!disabled}
          selectedRowKeys={selected}
          onSelectedRowKeysChange={(keys) => setSelection({ source: variables, keys })}
          tableLayout="fixed"
          scroll={{ x: 720 }}
          locale={{ emptyText: '暂无流程变量' }}
          columns={[
            {
              title: <RequiredDetailColumnTitle>编码</RequiredDetailColumnTitle>,
              dataIndex: 'key',
              width: 110,
              ellipsis: true,
              render: (value: string, row) =>
                disabled ? (
                  value
                ) : (
                  <Input
                    aria-label="变量编码"
                    variant="borderless"
                    value={value}
                    maxLength={64}
                    onChange={(event) => change(row.position, { key: event.target.value })}
                  />
                ),
            },
            {
              title: '名称',
              dataIndex: 'name',
              width: 100,
              ellipsis: true,
              render: (value: string, row) =>
                disabled ? (
                  value
                ) : (
                  <Input
                    aria-label="变量名称"
                    variant="borderless"
                    value={value}
                    onChange={(event) => change(row.position, { name: event.target.value })}
                  />
                ),
            },
            {
              title: '可用于通知',
              dataIndex: 'allowNotice',
              width: 100,
              align: 'center',
              render: (value: boolean | undefined, row) =>
                disabled || !administrator ? (
                  value ? (
                    '是'
                  ) : (
                    '否'
                  )
                ) : (
                  <Checkbox
                    aria-label="可用于通知"
                    checked={!!value}
                    title={participantKeys.has(row.key) ? '人员变量不可用于通知' : undefined}
                    // 旧草稿可能同时勾选通知并用于人员解析，允许取消，不可再次勾选。
                    disabled={participantKeys.has(row.key) && !value}
                    onChange={(event) =>
                      change(row.position, { allowNotice: event.target.checked || undefined })
                    }
                  />
                ),
            },
            {
              title: '默认值',
              dataIndex: 'defaultValue',
              width: 100,
              ellipsis: true,
              render: (value: string | undefined, row) =>
                disabled ? (
                  value
                ) : (
                  <Input
                    aria-label="变量默认值"
                    variant="borderless"
                    value={value ?? ''}
                    onChange={(event) => change(row.position, { defaultValue: event.target.value })}
                  />
                ),
            },
            {
              title: <RequiredDetailColumnTitle>类型</RequiredDetailColumnTitle>,
              dataIndex: 'type',
              width: 86,
              ellipsis: true,
              render: (value: Variable['type'], row) =>
                disabled || row.source ? (
                  value === 'TEXT' ? (
                    '文本'
                  ) : (
                    '数值'
                  )
                ) : (
                  <Select
                    aria-label="变量类型"
                    variant="borderless"
                    value={value}
                    options={types}
                    onChange={(type) => change(row.position, { type })}
                  />
                ),
            },
            {
              title: '取值来源',
              dataIndex: 'source',
              width: 144,
              ellipsis: true,
              render: (value: string | undefined, row) =>
                disabled ? (
                  (sources.find((source) => source.value === value)?.label ?? value)
                ) : (
                  <Select
                    aria-label="取值来源"
                    variant="borderless"
                    allowClear
                    value={value}
                    placeholder="默认值或节点输出"
                    options={sources}
                    onChange={(source) =>
                      change(row.position, {
                        source,
                        type: source ? (business?.conditionFields[source] ?? row.type) : row.type,
                      })
                    }
                  />
                ),
            },
          ]}
        />
      </div>
    );
  }

  return (
    <>
      {renderTable(false)}
      {expanded && (
        <AppModal
          title="流程变量"
          open
          bodyMode="fixed"
          width={840}
          onCancel={() => setExpanded(false)}
          footer={
            <Button type="primary" disabled={false} onClick={() => setExpanded(false)}>
              关闭
            </Button>
          }
        >
          <div className="sm-wf-dialog">{renderTable(true)}</div>
        </AppModal>
      )}
    </>
  );
}
