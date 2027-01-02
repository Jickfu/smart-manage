import { useState } from 'react';
import { Button, Card, Flex, Select, Table, Typography } from 'antd';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { openBusinessBill } from '@/services/navigationService';
import { retainedPageLimitMessage } from '@/stores/workbench';
import { reportGroupName, statusName } from './reportDisplay';
import type { ReportResult, ReportLineRow } from './types';

/** 全部可见行均来自同次查询。列设置与前端分页只影响展示，导出仍按原范围与发布定义执行。 */
export default function ReportLines({
  result,
  group,
  clear,
}: {
  result: ReportResult;
  group?: string;
  clear: () => void;
}) {
  const feedback = useOperationFeedback();
  const table = result.table!;
  const [chosen, setChosen] = useState<string[]>();
  const shown = table.columns.filter(
    (column) => !chosen || chosen.includes(column.id) || column.id === '$number',
  );
  async function open(row: ReportLineRow) {
    const status = await openBusinessBill({
      objectKey: result.definition.objectKey,
      id: row.billId,
      editable: false,
    });
    if (status.status === 'failed') feedback.fromError(status.error, '打开单据失败');
    if (status.status === 'capacity-exceeded') feedback.warning(retainedPageLimitMessage());
  }
  const rows = group ? table.rows.filter((row) => row.group === group) : table.rows;
  return (
    <Card
      size="small"
      title={group ? '分组明细 · ' + reportGroupName(result.definition, group) : '执行明细'}
      extra={
        <Flex gap="small" align="center">
          {group && (
            <Button type="link" onClick={clear}>
              查看全部
            </Button>
          )}
          <Typography.Text type="secondary">
            {result.queriedAt} · 共 {rows.length} 行
          </Typography.Text>
          <Select
            aria-label="显示列"
            mode="multiple"
            maxTagCount="responsive"
            className="sm-report-keyword"
            allowClear
            placeholder="全部输出列"
            value={chosen}
            options={table.columns
              .filter((column) => column.id !== '$number')
              .map((column) => ({ value: column.id, label: column.title }))}
            onChange={(value) => setChosen(value.length ? value : undefined)}
          />
        </Flex>
      }
    >
      <Table<ReportLineRow>
        size="small"
        rowKey={(row) => row.billId + '/' + row.lineId}
        scroll={{ x: 'max-content' }}
        dataSource={rows}
        pagination={{ pageSize: 20, hideOnSinglePage: true, showSizeChanger: false }}
        columns={shown.map((column) => ({
          key: column.id,
          title: column.title,
          align: column.numeric ? 'right' : 'left',
          render: (_value, row) => {
            const value = row.cells[column.id];
            if (column.id === '$number' && result.definition.lines?.drill)
              return (
                <Button size="small" type="link" onClick={() => void open(row)}>
                  {value}
                </Button>
              );
            return value == null ? '—' : column.id === '$status' ? statusName(value) : value;
          },
        }))}
        summary={() =>
          !group &&
          table.subtotals.map((item) => (
            <Table.Summary.Row key={item.unit}>
              {shown.map((column, index) => (
                <Table.Summary.Cell
                  key={column.id}
                  index={index}
                  align={column.numeric ? 'right' : 'left'}
                >
                  {index === 0
                    ? '合计 ' + item.unit + ' · ' + item.count + ' 行'
                    : column.numeric
                      ? (item.totals[column.id] ?? '—')
                      : ''}
                </Table.Summary.Cell>
              ))}
            </Table.Summary.Row>
          ))
        }
      />
    </Card>
  );
}
