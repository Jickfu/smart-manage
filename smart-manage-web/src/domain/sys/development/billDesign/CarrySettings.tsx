import { useState, type Key } from 'react';
import { Button, Flex, Input, Select, Tree } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import {
  EditableDetailTable,
  RequiredDetailColumnTitle,
} from '@/domain/common/component/EditableDetailTable';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import type { BillObjectDetail } from '../billObject/types';
import type { BillDefinition, BillField } from '../billRuntime/types';
import { referenceProperties } from '../billRuntime/billValues';
import {
  carryEntities,
  carryRows,
  carryTargetIssue,
  compileCarry,
  type CarryRow,
} from './carryModel';
import { designId } from './model';
import FieldSelector from './FieldSelector';
import { propertyType } from './referenceModel';
import Property from './Property';
import './referenceSettings.css';

interface Props {
  definition: BillDefinition;
  source: BillField;
  detail?: BillObjectDetail;
  change: (mutate: (draft: BillDefinition) => void) => void;
  receiver?: BillField;
}

function CarryDialog({
  source,
  definition,
  change,
  detail,
  receiver,
  initial,
  onCancel,
}: Props & { initial: CarryRow[]; onCancel: () => void }) {
  const feedback = useOperationFeedback();
  const [rows, setRows] = useState(initial);
  const [selected, setSelected] = useState<Key[]>(() =>
    initial.filter((row) => row.targetId === receiver?.id).map((row) => row.key),
  );
  const [checked, setChecked] = useState<Key[]>([]);
  const [keyword, setKeyword] = useState('');
  const entities = carryEntities(definition, source);
  const properties = referenceProperties(source).map((item) => ({
    ...item,
    code: detail?.fields.find((field) => 'field:' + field.id === item.id)?.key ?? item.id,
  }));
  const matching = properties.filter((item) =>
    [item.name, item.code, item.id].some((value) =>
      value.toLowerCase().includes(keyword.trim().toLowerCase()),
    ),
  );
  function add() {
    const added = properties
      .filter((item) => checked.includes(item.id))
      .map((item) => ({
        key: designId(),
        property: item.id,
        entityId: entities[0]!.id,
        targetId: '',
        mode: 'PICK' as const,
      }));
    setRows([...rows, ...added]);
    setChecked([]);
    setSelected(added.map((row) => row.key));
  }
  function update(row: CarryRow, patch: Partial<CarryRow>) {
    setRows(rows.map((item) => (item.key === row.key ? { ...item, ...patch } : item)));
  }
  function confirm() {
    if (rows === initial) return onCancel();
    const result = compileCarry(definition, source, rows);
    if (typeof result === 'string') return feedback.warning(result);
    change((draft) => {
      draft.entities = result.entities;
      draft.rules = result.rules;
    });
    onCancel();
  }
  return (
    <AppModal
      title={'字段携带 · ' + source.name}
      open
      width={1140}
      bodyMode="fixed"
      onCancel={onCancel}
      footer={
        <>
          <Button onClick={onCancel}>取消</Button>
          <Button type="primary" onClick={confirm}>
            确定
          </Button>
        </>
      }
    >
      <div className="sm-app-modal-content sm-bd-reference-editor sm-bd-carry">
        <div className="sm-bd-reference-sidebar">
          <Flex vertical gap={8}>
            <Input
              allowClear
              aria-label="搜索来源属性"
              placeholder="搜索名称或编码"
              value={keyword}
              onChange={(event) => setKeyword(event.target.value)}
            />
            <Tree
              blockNode
              checkable
              selectable={false}
              defaultExpandAll
              checkedKeys={checked}
              treeData={[
                {
                  title: source.name,
                  key: 'source',
                  disableCheckbox: true,
                  children: matching.map((item) => ({
                    key: item.id,
                    title: (
                      <span
                        className="sm-bd-carry-source"
                        title={item.name + ' · ' + item.code + ' · ' + propertyType(item.type)}
                      >
                        <span>{item.name}</span>
                        <span>{item.code}</span>
                      </span>
                    ),
                  })),
                },
              ]}
              onCheck={(keys) => {
                const shown = new Set(matching.map((item) => item.id));
                const selectedKeys = Array.isArray(keys) ? keys : keys.checked;
                setChecked([
                  ...checked.filter((key) => !shown.has(String(key))),
                  ...selectedKeys.filter((key) => shown.has(String(key))),
                ]);
              }}
            />
          </Flex>
        </div>
        <div className="sm-bd-reference-main">
          <Flex align="center" gap={8}>
            <Button type="primary" disabled={!checked.length} onClick={add}>
              添加所选{checked.length ? '（' + checked.length + '）' : ''}
            </Button>
            <Button
              danger
              disabled={!selected.length}
              onClick={() => {
                setRows(rows.filter((row) => !selected.includes(row.key)));
                setSelected([]);
              }}
            >
              移除
            </Button>
          </Flex>
          <EditableDetailTable<CarryRow>
            editable
            dataSource={rows}
            tableLayout="fixed"
            selectedRowKeys={selected}
            onSelectedRowKeysChange={setSelected}
            locale={{ emptyText: '在左侧勾选属性，点击「添加所选」' }}
            scroll={{ x: 785 }}
            columns={[
              {
                title: '属性名称',
                key: 'property',
                ellipsis: true,
                render: (_, row) => (
                  <FieldSelector
                    aria-label="来源属性"
                    value={row.property}
                    options={properties.map((item) => ({
                      value: item.id,
                      label: item.name,
                      path: item.code,
                    }))}
                    onChange={(property) => update(row, { property, targetId: '' })}
                  />
                ),
              },
              {
                title: '属性编码',
                key: 'code',
                width: 120,
                ellipsis: true,
                render: (_, row) =>
                  properties.find((item) => item.id === row.property)?.code ?? row.property,
              },
              {
                title: <RequiredDetailColumnTitle>目标实体</RequiredDetailColumnTitle>,
                key: 'entity',
                width: 142,
                ellipsis: true,
                render: (_, row) => (
                  <FieldSelector
                    aria-label="目标实体"
                    value={row.entityId}
                    options={entities.map((item) => ({
                      value: item.id,
                      label: item.name,
                      path: item.key,
                    }))}
                    onChange={(entityId) => update(row, { entityId, targetId: '' })}
                  />
                ),
              },
              {
                title: <RequiredDetailColumnTitle>接收字段</RequiredDetailColumnTitle>,
                key: 'target',
                width: 178,
                ellipsis: true,
                render: (_, row) => {
                  const fields = entities.find((item) => item.id === row.entityId)?.fields ?? [];
                  const targets = fields.filter(
                    (field) => !carryTargetIssue(definition, source, row, field),
                  );
                  return (
                    <FieldSelector
                      aria-label="接收字段"
                      placeholder="选择接收字段"
                      value={row.targetId}
                      notFoundContent="没有匹配且可编辑的接收字段"
                      options={targets.map((item) => ({
                        value: item.id,
                        label: item.name,
                        path: item.key,
                      }))}
                      onChange={(targetId) => update(row, { targetId })}
                    />
                  );
                },
              },
              {
                title: '填入方式',
                key: 'mode',
                width: 125,
                ellipsis: true,
                render: (_, row) => (
                  <Select
                    aria-label="填入方式"
                    value={row.mode}
                    options={[
                      { value: 'PICK', label: '选择时带入' },
                      { value: 'EMPTY', label: '仅补空值' },
                      { value: 'COMPUTE', label: '持续计算' },
                    ]}
                    onChange={(mode) => update(row, { mode })}
                  />
                ),
              },
            ]}
          />
          <div className="sm-bd-note">
            选择时带入的值可以修改。持续计算由业务规则维护，接收字段只读。只需显示当前属性时可直接在列表中添加属性列。
          </div>
        </div>
      </div>
    </AppModal>
  );
}

export default function CarrySettings(props: Props) {
  const [open, setOpen] = useState(false);
  const initial = carryRows(props.definition, props.source);
  return (
    <Property title="字段携带">
      <Button type="link" size="small" aria-label="配置字段携带" onClick={() => setOpen(true)}>
        {props.receiver
          ? '查看来源映射'
          : initial.length
            ? '已设 ' + initial.length + ' 项'
            : '配置映射'}
      </Button>
      {open && <CarryDialog {...props} initial={initial} onCancel={() => setOpen(false)} />}
    </Property>
  );
}
