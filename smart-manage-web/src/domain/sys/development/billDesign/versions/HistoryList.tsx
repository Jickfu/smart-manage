import { Button, Flex, Table, Tag, Typography } from 'antd';
import type { DesignHistory } from './types';

function origins(versions: number[]) {
  return versions.map((version) => 'V' + version).join('、');
}

export function HistoryList({
  history,
  preview,
  restore,
}: {
  history: DesignHistory;
  preview: (sourceVersion: number) => void;
  restore?: (sourceVersion: number) => void;
}) {
  return (
    <Flex vertical gap="small">
      <Typography.Text type="secondary">
        已保存草稿 {history.version} ·{' '}
        {history.publishedVersion ? '当前生效 V' + history.publishedVersion : '尚未发布'}
        {!!history.restoredFrom?.length && '　草稿采用自 ' + origins(history.restoredFrom)}
      </Typography.Text>
      <Table
        size="small"
        rowKey="publishedVersion"
        scroll={{ x: 936 }}
        pagination={false}
        dataSource={history.releases}
        locale={{ emptyText: '尚无已发布的版本' }}
        columns={[
          {
            title: '版本',
            width: 130,
            render: (_value, row) => (
              <Flex align="center" gap={6}>
                V{row.publishedVersion}
                {row.publishedVersion === history.publishedVersion && (
                  <Tag color="success">生效中</Tag>
                )}
              </Flex>
            ),
          },
          { title: '名称', dataIndex: 'name', width: 148 },
          { title: '发布人', dataIndex: 'publisher', width: 110 },
          { title: '发布时间', dataIndex: 'publishedAt', width: 180 },
          { title: '来源', dataIndex: 'source' },
          {
            title: '采用版本',
            width: 108,
            render: (_value, row) => (row.restoredFrom?.length ? origins(row.restoredFrom) : '—'),
          },
          {
            title: '操作',
            width: 152,
            fixed: 'end',
            render: (_value, row) => (
              <Flex>
                <Button type="link" size="small" onClick={() => preview(row.publishedVersion)}>
                  预览
                </Button>
                {restore && row.publishedVersion < history.publishedVersion && (
                  <Button type="link" size="small" onClick={() => restore(row.publishedVersion)}>
                    生成修正稿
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
