import { Alert, Flex, Table, Tag, Typography } from 'antd';
import type { PhysicalItem } from './types';

const labels = { TABLE: '实体表', COLUMN: '字段', CONSTRAINT: '约束', INDEX: '索引' };

export function PhysicalStructure({ items }: { items: PhysicalItem[] }) {
  const drift = items.filter((row) => row.drift).length;
  return (
    <Flex vertical gap="small">
      {drift ? (
        <Alert type="error" showIcon title={'现场结构存在 ' + drift + ' 处差异，请核对后再发布'} />
      ) : null}
      <Typography.Text type="secondary">
        已发布结构始终取当前生效版。目标列展示所选版本的定义，实际变更以发布预检为准。
      </Typography.Text>
      <Table
        size="small"
        rowKey="position"
        scroll={{ x: 1180 }}
        pagination={false}
        dataSource={items.map((item, position) => ({ ...item, position }))}
        locale={{ emptyText: '暂无可对照的物理结构' }}
        columns={[
          { title: '类型', width: 85, render: (_value, item) => labels[item.kind] },
          { title: '名称', dataIndex: 'name', width: 122 },
          { title: '业务编码', dataIndex: 'key', width: 132 },
          { title: '物理表', dataIndex: 'tableName', width: 170 },
          { title: '物理列', dataIndex: 'column', width: 136 },
          { title: '已发布', dataIndex: 'published' },
          { title: '现场实际值', dataIndex: 'actual' },
          { title: '目标值', dataIndex: 'candidate' },
          {
            title: '现场状态',
            width: 98,
            render: (_value, item) => (item.drift ? <Tag color="error">有差异</Tag> : '一致'),
          },
        ]}
      />
    </Flex>
  );
}
