import { Table } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { resourceName, type ResourceType } from './resources';
import { EvolutionDetails } from './EvolutionDetails';
import { changeSummary, type BillEvolution } from './evolution';

type Change = ResourceType & {
  name: string;
  key: string;
  changes: string[];
  evolution?: BillEvolution | null;
};

export function ResourceChanges<Row extends Change>({
  items,
  executed,
  columns,
  rowKey,
}: {
  items: Row[];
  executed: boolean;
  columns: ColumnsType<Row>;
  rowKey?: (row: Row) => string;
}) {
  // 执行后同一流程的授权与各条审批方案应同时可见，不能只展示第一条切换结果。
  const summarySize = (item: Row) => (executed && item.kind === 'FLOW' ? item.changes.length : 2);
  return (
    <Table<Row>
      size="small"
      tableLayout="fixed"
      pagination={false}
      rowKey={rowKey ?? ((item) => item.kind + ':' + item.key)}
      dataSource={items}
      scroll={{ x: 950 }}
      expandable={{
        rowExpandable: (item) => !!item.evolution || item.changes.length > summarySize(item),
        expandRowByClick: true,
        expandedRowRender: (item) => (
          <>
            {item.evolution ? (
              <EvolutionDetails
                evolution={item.evolution}
                executed={executed}
                notes={item.changes.slice(summarySize(item))}
              />
            ) : (
              <ul>
                {item.changes.slice(summarySize(item)).map((value, index) => (
                  <li key={index}>{value}</li>
                ))}
              </ul>
            )}
          </>
        ),
      }}
      columns={[
        {
          title: '类型',
          dataIndex: 'kind',
          width: 94,
          render: (_value, item) => resourceName(item),
        },
        {
          title: '名称',
          dataIndex: 'name',
          width: 150,
          ellipsis: true,
        },
        { title: '编码', dataIndex: 'key', width: 198, ellipsis: true },
        ...columns,
        {
          title: executed ? '执行详情' : '变更摘要',
          dataIndex: 'changes',
          render: (changes: string[], item) => (
            <>
              {item.evolution && <div>{changeSummary([item])}</div>}
              {changes.length
                ? changes
                    .slice(0, summarySize(item))
                    .map((value, index) => <div key={index}>{value}</div>)
                : '—'}
            </>
          ),
        },
      ]}
    />
  );
}
