import { useState } from 'react';
import { Flex, Select, Table } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import ListTableShell from '@/domain/common/page/list/ListTableShell';
import { useLocalPagination } from '@/domain/common/page/list/useLocalList';

/** 比较结果内嵌表格复用元信息和分页区，刷新仍由当前版本组合统一发起。 */
export function ComparisonTable<Row extends object>({
  columns,
  rows,
  rowKey,
  caption,
  filter,
}: {
  columns: ColumnsType<Row>;
  rows: Row[];
  rowKey: (row: Row) => string;
  caption: string;
  filter?: { placeholder: string; options: string[]; value: (row: Row) => string };
}) {
  const [selection, setSelection] = useState<string[]>([]);
  const list = useLocalPagination();
  const page = list.paginate(
    filter && selection.length ? rows.filter((row) => selection.includes(filter.value(row))) : rows,
  );
  return (
    <>
      <Flex align="center" gap={8} wrap>
        {filter && (
          <Select<string[]>
            mode="multiple"
            allowClear
            maxTagCount="responsive"
            className="sm-ws-small-select"
            aria-label={filter.placeholder}
            placeholder={filter.placeholder}
            options={filter.options.map((label) => ({ label, value: label }))}
            value={selection}
            onChange={(values) => {
              setSelection(values);
              list.resetPage();
            }}
          />
        )}
        <span className="sm-ws-caption">{caption}</span>
      </Flex>
      <ListTableShell
        total={page.total}
        pageNum={page.pageNum}
        pageSize={page.pageSize}
        onPageChange={page.onPageChange}
        table={
          <Table<Row>
            className="sm-list-table sm-table-fill"
            size="small"
            columns={columns}
            rowKey={rowKey}
            dataSource={page.dataSource}
            pagination={false}
            // 仅启用表头分离，实际高度与横向滚动由列表容器提供。
            scroll={{ x: 'max-content', y: 1 }}
          />
        }
      />
    </>
  );
}
