import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import ReloadOutlined from '@ant-design/icons/ReloadOutlined';
import { Button, Flex, Input, Table, Tag, Typography } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import type { PublicationReceipt } from '../../delivery/evolution';
import { EvolutionDetails } from '../../delivery/EvolutionDetails';
import { billDesignApi } from '../api';
import { billDesignKeys } from '../queryKeys';

const statuses = {
  COMMITTED: { color: 'success', label: '已提交' },
  ROLLED_BACK: { color: 'error', label: '已回滚' },
  REJECTED: { color: 'warning', label: '未执行' },
};

export default function PublicationReceipts({
  objectKey,
  close,
}: {
  objectKey: string;
  close: () => void;
}) {
  const [search, setSearch] = useState('');
  const token = search.trim().toLowerCase();
  const requestId = /^[\da-f]{8}(?:-[\da-f]{4}){3}-[\da-f]{12}$/.test(token) ? token : undefined;
  const query = useQuery({
    queryKey: [...billDesignKeys.receipts(objectKey), requestId],
    queryFn: async ({ signal }) => {
      if (!requestId) return billDesignApi.receipts(objectKey, signal);
      const record = await billDesignApi.receipt({ objectKey, requestId }, signal);
      return record ? [record] : [];
    },
    gcTime: 0,
    meta: { errorPresentation: 'local' },
  });
  const records = (query.data ?? []).filter((row) => row.requestId.toLowerCase().includes(token));
  return (
    <AppModal
      title={'发布记录 · ' + objectKey}
      width={1100}
      resizable
      open
      bodyMode="fixed"
      onCancel={close}
      footer={<Button onClick={close}>关闭</Button>}
    >
      <Flex vertical gap="small" className="sm-app-modal-content">
        <Flex align="center" gap="small">
          <Input
            aria-label="搜索请求号"
            placeholder="搜索最近 30 次发布，输入完整请求号可查询更早记录"
            value={search}
            allowClear
            onChange={(event) => setSearch(event.target.value)}
          />
          <Button
            type="text"
            title="刷新"
            aria-label="刷新发布记录"
            icon={<ReloadOutlined />}
            loading={query.isFetching}
            onClick={() => void query.refetch()}
          />
        </Flex>
        {query.error ? (
          <RequestErrorState error={query.error} onRetry={() => void query.refetch()} />
        ) : (
          <Table<PublicationReceipt>
            size="small"
            pagination={false}
            rowKey="requestId"
            loading={query.isPending}
            scroll={{ x: 900 }}
            dataSource={records}
            locale={{ emptyText: search ? '没有匹配的发布记录' : '暂无发布记录' }}
            expandable={{
              rowExpandable: (row) => !!row.evolution,
              expandedRowRender: (row) =>
                row.evolution && (
                  <EvolutionDetails
                    evolution={row.evolution}
                    executed={row.status === 'COMMITTED'}
                  />
                ),
            }}
            columns={[
              {
                title: '执行结果',
                width: 104,
                render: (_value, row) => (
                  <Tag color={statuses[row.status].color}>{statuses[row.status].label}</Tag>
                ),
              },
              {
                title: '发布前',
                width: 96,
                render: (_value, row) =>
                  row.previousVersion ? 'V' + row.previousVersion : '未发布',
              },
              {
                title: '生效版本',
                width: 100,
                render: (_value, row) => (row.publishedVersion ? 'V' + row.publishedVersion : '—'),
              },
              {
                title: '请求号',
                width: 348,
                render: (_value, row) => (
                  <Typography.Text copyable>{row.requestId}</Typography.Text>
                ),
              },
              { title: '说明', dataIndex: 'message' },
            ]}
          />
        )}
      </Flex>
    </AppModal>
  );
}
