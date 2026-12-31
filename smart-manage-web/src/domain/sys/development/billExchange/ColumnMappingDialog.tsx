import { useState } from 'react';
import { Button, Checkbox, Flex, Input, Space, Table, Typography } from 'antd';
import UpOutlined from '@ant-design/icons/UpOutlined';
import DownOutlined from '@ant-design/icons/DownOutlined';
import type { ColumnsType } from 'antd/es/table';
import AppModal from '@/domain/common/component/AppModal';
import { copyColumns, moveColumn, validateColumns, type ColumnDraft } from './columnMapping';
import type { ColumnOption, ExchangeColumn } from './types';

interface Props {
  title: string;
  columns: ColumnOption[];
  maxColumns: number;
  mapping?: ExchangeColumn[];
  submitLabel: string;
  onCancel: () => void;
  onApply: (columns: ExchangeColumn[]) => void;
}

export default function ColumnMappingDialog({
  title,
  columns,
  maxColumns,
  mapping,
  submitLabel,
  onCancel,
  onApply,
}: Props) {
  const [rows, setRows] = useState(() => copyColumns(columns, mapping));
  const { columns: chosen, invalid } = validateColumns(rows);
  const all = rows.length > 0 && chosen.length === rows.length;
  const tooMany = chosen.length > maxColumns;
  let hint = '带 * 的列必须保留，表头与顺序仅对本次操作生效。';
  if (tooMany) hint = '最多选择 ' + maxColumns + ' 列，请减少已选字段。';
  else if (invalid.size) hint = '表头名称不能为空、重复或包含控制字符。';
  const some = rows.some((row) => !row.required && row.selected);
  function update(key: string, change: Partial<ColumnDraft>) {
    setRows((current) => current.map((row) => (row.key === key ? { ...row, ...change } : row)));
  }
  const table: ColumnsType<ColumnDraft> = [
    {
      title: (
        <Checkbox
          aria-label="选择全部可选列"
          checked={all}
          indeterminate={!all && some}
          disabled={!rows.some((item) => !item.required)}
          onChange={(event) =>
            setRows(rows.map((row) => ({ ...row, selected: row.required || event.target.checked })))
          }
        />
      ),
      width: 48,
      align: 'center',
      render: (_value, row) => (
        <Checkbox
          aria-label={'选择' + row.title}
          checked={row.selected}
          disabled={row.required}
          onChange={(event) => update(row.key, { selected: event.target.checked })}
        />
      ),
    },
    { title: '字段编码', dataIndex: 'key', ellipsis: true, width: 178 },
    {
      title: '字段名称',
      dataIndex: 'title',
      ellipsis: true,
      width: 160,
      render: (_value, row) => (
        <>
          {row.required && <Typography.Text type="danger">* </Typography.Text>}
          {row.title}
        </>
      ),
    },
    {
      title: '表头名称',
      width: 194,
      render: (_value, row) => (
        <Input
          aria-label={row.title + '表头名称'}
          maxLength={80}
          variant="underlined"
          value={row.heading}
          status={invalid.has(row.key) ? 'error' : undefined}
          disabled={!row.selected}
          onChange={(event) => update(row.key, { heading: event.target.value })}
        />
      ),
    },
    { title: '说明', dataIndex: 'description', width: 216 },
    {
      title: '顺序',
      align: 'center',
      width: 84,
      render: (_value, row, index) => (
        <Space size={0}>
          <Button
            size="small"
            type="text"
            aria-label={'上移' + row.title}
            title="上移"
            icon={<UpOutlined />}
            disabled={!index}
            onClick={() => setRows(moveColumn(rows, index, -1))}
          />
          <Button
            size="small"
            type="text"
            aria-label={'下移' + row.title}
            title="下移"
            icon={<DownOutlined />}
            disabled={index === rows.length - 1}
            onClick={() => setRows(moveColumn(rows, index, 1))}
          />
        </Space>
      ),
    },
  ];
  return (
    <AppModal
      title={title}
      open
      width={972}
      onCancel={onCancel}
      footer={
        <>
          <Button onClick={onCancel}>取消</Button>
          <Button
            type="primary"
            disabled={!chosen.length || !!invalid.size || tooMany}
            onClick={() => onApply(chosen)}
          >
            {submitLabel}
          </Button>
        </>
      }
    >
      <Flex className="sm-app-modal-content" vertical gap={8}>
        <Flex justify="space-between" align="center">
          <Typography.Text type={invalid.size || tooMany ? 'danger' : 'secondary'}>
            已选 {chosen.length} / {rows.length} 列。
            {hint}
          </Typography.Text>
          <Button type="link" onClick={() => setRows(copyColumns(columns))}>
            恢复默认
          </Button>
        </Flex>
        <Table
          rowKey="key"
          size="small"
          columns={table}
          dataSource={rows}
          scroll={{ x: 880, y: '42vh' }}
          pagination={false}
        />
      </Flex>
    </AppModal>
  );
}
