import { useState } from 'react';
import { Button, Checkbox, Flex, Input, InputNumber, Select, Space, Table } from 'antd';
import { generateUUID } from '@/utils';
import { BeijingDatePicker } from '@/domain/common/component/BeijingDatePicker';
import { DATE_FORMAT, parseBeijingTime } from '@/domain/common/component/beijingTime';
import BillReferenceInput from '../../billRuntime/BillReferenceInput';
import type { BillEntity, BillRecord, PublishedBill } from '../../billRuntime/types';
import { hasRemaining } from './pushQuantity';
import type { Allocation, ParameterValue } from './batchAllocation';
import type { PushOption } from './types';

interface Props {
  target: PublishedBill;
  entry: BillEntity;
  distribution: NonNullable<PushOption['distribution']>;
  appendTo?: BillRecord;
  rows: Allocation[];
  onChange: (value: Allocation[]) => void;
}
export default function BatchAllocationTable({
  target,
  entry,
  distribution,
  appendTo,
  rows,
  onChange,
}: Props) {
  const { definition, publishedVersion } = target;
  const [keyword, setKeyword] = useState('');
  const [onlySelected, setOnlySelected] = useState(false);
  const search = keyword.trim().toLowerCase();
  const visible = rows.filter(
    (item) =>
      (!onlySelected || item.selected) &&
      (!search ||
        [item.source.number, item.source.bizDate, item.row.label].some((value) =>
          value?.toLowerCase().includes(search),
        )),
  );
  const selection = rows.filter((item) => item.selected).map((item) => item.key);
  const patch = (item: Allocation, delta: Partial<Allocation>) =>
    onChange(rows.map((row) => (row === item ? { ...item, ...delta } : row)));
  const mergeOptions = appendTo?.entries[entry.key]?.map((line, index) => ({
    value: line.id,
    label:
      '第 ' +
      (index + 1) +
      ' 行 · ' +
      Object.values(line.values).filter(Boolean).slice(0, 2).join(' '),
  }));
  const parameters = distribution.parameters.map((param) => {
    const field = definition.entities
      .flatMap((entity) => entity.fields)
      .find((candidate) => candidate.id === param.fieldId);
    return {
      title: param.name,
      width: 210,
      key: param.fieldId,
      render: (_: unknown, item: Allocation) => {
        const value = item.values[param.fieldId];
        const text = typeof value === 'string' ? value : undefined;
        const change = (next: ParameterValue) =>
          patch(item, { selected: true, values: { ...item.values, [param.fieldId]: next } });
        if (!hasRemaining(item.row)) return '无剩余量';
        if (!field || field.access) return '该字段不可写';
        if (param.type === 'REFERENCE')
          return (
            <BillReferenceInput
              definition={definition}
              published={{ objectKey: definition.objectKey, publishedVersion }}
              field={field}
              value={typeof value === 'object' ? value : null}
              onChange={(next) => change(next && !Array.isArray(next) ? next : '')}
            />
          );
        if (param.type === 'DATE')
          return (
            <BeijingDatePicker
              value={text ? parseBeijingTime(text, DATE_FORMAT) : null}
              onChange={(date) => change(date?.format(DATE_FORMAT) ?? '')}
            />
          );
        if (['INTEGER', 'DECIMAL'].includes(param.type))
          return (
            <InputNumber
              stringMode
              controls={false}
              value={text}
              onChange={(next) => change(String(next ?? ''))}
            />
          );
        return (
          <Input
            aria-label={param.name}
            value={text}
            maxLength={field.maxLength ?? undefined}
            onChange={(event) => change(event.target.value)}
          />
        );
      },
    };
  });
  return (
    <Flex vertical gap="small">
      <Space align="center">
        <Input
          allowClear
          placeholder="搜索单号、日期或行内容"
          aria-label="搜索待分配明细"
          value={keyword}
          onChange={(event) => setKeyword(event.target.value)}
        />
        <Checkbox
          checked={onlySelected}
          onChange={(event) => setOnlySelected(event.target.checked)}
        >
          只看已选
        </Checkbox>
        <Button
          type="link"
          disabled={!selection.length}
          onClick={() => {
            setOnlySelected(false);
            onChange(rows.map((item) => ({ ...item, selected: false })));
          }}
        >
          清空选择
        </Button>
      </Space>
      <Table<Allocation>
        rowKey="key"
        size="small"
        scroll={{ x: 'max-content', y: 'clamp(160px, calc(60vh - 176px), 440px)' }}
        pagination={{ defaultPageSize: 20, hideOnSinglePage: true, showSizeChanger: false }}
        dataSource={visible}
        rowSelection={{
          preserveSelectedRowKeys: true,
          selectedRowKeys: selection,
          getCheckboxProps: (item) => ({ disabled: !hasRemaining(item.row) }),
          onChange: (keys) => {
            const picked = new Set(keys);
            onChange(rows.map((item) => ({ ...item, selected: picked.has(item.key) })));
          },
        }}
        columns={[
          { title: '源单编码', width: 164, render: (_, item) => item.source.number },
          {
            title: '源行',
            width: 160,
            ellipsis: true,
            render: (_, item) => item.row.position + ' · ' + item.row.label,
          },
          { title: '已推量', width: 88, align: 'right', render: (_, item) => item.row.used },
          { title: '剩余量', width: 88, align: 'right', render: (_, item) => item.row.remaining },
          {
            title: '本次数量',
            width: 132,
            render: (_, item) => (
              <InputNumber
                aria-label="本次数量"
                stringMode
                controls={false}
                disabled={!hasRemaining(item.row)}
                value={item.amount}
                onChange={(value) => patch(item, { selected: true, amount: String(value ?? '') })}
              />
            ),
          },
          ...parameters,
          ...(distribution.merge && appendTo
            ? [
                {
                  title: '合入原行',
                  width: 160,
                  render: (_: unknown, item: Allocation) => (
                    <Select
                      className="sm-edit-control-full"
                      placeholder="新增一行"
                      allowClear
                      disabled={!hasRemaining(item.row)}
                      value={item.mergeRowId}
                      options={mergeOptions}
                      onChange={(value) => patch(item, { mergeRowId: value })}
                    />
                  ),
                },
              ]
            : []),
          {
            title: '操作',
            width: 162,
            fixed: 'end',
            render: (_, item) => (
              <Flex>
                <Button
                  size="small"
                  type="link"
                  disabled={!hasRemaining(item.row)}
                  onClick={() =>
                    // 分页和过滤后的下标不再对应分配顺序，拆分须定位原行。
                    onChange(
                      rows.flatMap((row) =>
                        row === item
                          ? [
                              { ...item, selected: true },
                              { ...item, selected: true, key: generateUUID(), amount: '' },
                            ]
                          : [row],
                      ),
                    )
                  }
                >
                  拆分
                </Button>
                {parameters.length > 0 && (
                  <Button
                    size="small"
                    type="link"
                    disabled={!item.selected}
                    onClick={() =>
                      onChange(
                        rows.map((row) => (row.selected ? { ...row, values: item.values } : row)),
                      )
                    }
                  >
                    填充勾选行
                  </Button>
                )}
                {item.key !== item.source.id + ':' + item.row.id && (
                  <Button
                    size="small"
                    type="link"
                    onClick={() => onChange(rows.filter((row) => row !== item))}
                  >
                    移除
                  </Button>
                )}
              </Flex>
            ),
          },
        ]}
      />
    </Flex>
  );
}
