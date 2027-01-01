import { Button, Flex, InputNumber, Table, Typography } from 'antd';
import ReloadOutlined from '@ant-design/icons/ReloadOutlined';
import { hasRemaining, quantityIssue, type Quantities } from './pushQuantity';
import type { QuantityEntry, QuantityRow } from './types';

interface Props {
  entries: QuantityEntry[];
  value: Quantities;
  disabled: boolean;
  error?: string;
  onChange: (value: Quantities) => void;
  onRefresh: () => void;
  refreshing: boolean;
}

export default function QuantitySelection({
  entries,
  value,
  disabled,
  error,
  onChange,
  onRefresh,
  refreshing,
}: Props) {
  const available = entries.some((entry) => entry.rows.some(hasRemaining));
  return (
    <Flex vertical gap="small">
      <Flex align="center" justify="space-between" gap="small">
        <Typography.Text type={error ? 'danger' : 'secondary'} role={error ? 'alert' : undefined}>
          {error ??
            (available
              ? '勾选需要下推的源行，本次数量默认为该行剩余量，可按需调小。'
              : '当前没有剩余量大于零的可用源行。')}
        </Typography.Text>
        <Button
          type="link"
          size="small"
          aria-label="刷新剩余量"
          title="刷新剩余量"
          icon={<ReloadOutlined />}
          disabled={disabled}
          loading={refreshing}
          onClick={onRefresh}
        />
      </Flex>
      {entries.map((entry) => {
        const selected = value.get(entry.sourceEntryId);
        const update = (next: ReadonlyMap<string, string>) =>
          onChange(new Map(value).set(entry.sourceEntryId, next));
        return (
          <Flex key={entry.sourceEntryId} vertical gap="small">
            <Typography.Text>
              {entry.sourceEntryName} → {entry.targetEntryName}　{entry.fieldName}
            </Typography.Text>
            <Table<QuantityRow>
              rowKey="id"
              size="small"
              dataSource={entry.rows}
              pagination={{ pageSize: 8, hideOnSinglePage: true, showSizeChanger: false }}
              locale={{ emptyText: '暂无符合条件的源行' }}
              rowSelection={{
                selectedRowKeys: selected ? [...selected.keys()] : [],
                // 编辑本次数量时保留其他行的勾选。没有剩余量的行仅供核对。
                getCheckboxProps: (row) => ({
                  'aria-label': '勾选' + entry.sourceEntryName + '第' + row.position + '行',
                  disabled: disabled || !hasRemaining(row),
                }),
                onChange: (keys) => {
                  const checked = new Set(keys);
                  const next = new Map<string, string>();
                  for (const row of entry.rows) {
                    if (checked.has(row.id) && hasRemaining(row))
                      next.set(row.id, selected?.get(row.id) ?? row.remaining);
                  }
                  update(next);
                },
              }}
              columns={[
                { title: '源行', dataIndex: 'position', width: 64, ellipsis: true },
                {
                  title: '行摘要',
                  dataIndex: 'label',
                  ellipsis: true,
                  render: (label: string) => label || '—',
                },
                {
                  title: '原量',
                  dataIndex: 'quantity',
                  width: 150,
                  ellipsis: true,
                  align: 'right',
                },
                { title: '已推量', dataIndex: 'used', width: 150, ellipsis: true, align: 'right' },
                {
                  title: '剩余量',
                  dataIndex: 'remaining',
                  width: 150,
                  ellipsis: true,
                  align: 'right',
                },
                {
                  title: '本次数量',
                  width: 188,
                  align: 'right',
                  render: (_text, row) => {
                    if (!hasRemaining(row)) return '—';
                    const amount = selected?.get(row.id);
                    const invalid = amount !== undefined && !!quantityIssue(entry, row, amount);
                    return (
                      <InputNumber<string>
                        aria-label={entry.sourceEntryName + '第' + row.position + '行本次数量'}
                        className="sm-edit-control-full"
                        stringMode
                        size="small"
                        controls={false}
                        disabled={disabled || amount === undefined}
                        value={amount || null}
                        status={invalid ? 'error' : undefined}
                        onChange={(next) => update(new Map(selected).set(row.id, next ?? ''))}
                      />
                    );
                  },
                },
              ]}
            />
          </Flex>
        );
      })}
    </Flex>
  );
}
