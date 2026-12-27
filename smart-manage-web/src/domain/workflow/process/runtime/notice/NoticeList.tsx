import { useState } from 'react';
import { Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useProcessListAccess } from '../../useProcessListAccess';
import ListPage from '@/domain/common/page/list/ListPage';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';
import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import type { PageComponentProps } from '@/domain/common/page/types';
import { runtimeApi, runtimeKeys } from '../api';
import ManagementDialog from '../ManagementDialog';
import type { FlowNotice, NoticeStatus } from '../types';
import { useInstanceLink } from '../useInstanceLink';
import { noticeAccess } from './permissions';

const noticeLabels: Record<NoticeStatus, string> = {
  WAITING: '待发送',
  SENT: '已投递',
  FAILED: '投递失败',
  CANCELLED: '已取消',
};

const columnFeatures: ListColumnFeatures = {
  number: { label: '单据编号', filter: { type: 'string' }, sorter: true },
  recipientName: { label: '收件人', filter: { type: 'string' }, sorter: true },
  status: {
    label: '投递状态',
    filter: {
      type: 'enum',
      options: Object.entries(noticeLabels).map(([value, label]) => ({ value, label })),
    },
    sorter: true,
  },
  createTime: { label: '创建时间', filter: { type: 'date' }, sorter: true },
};

export default function NoticeList({ appNumber, active, componentKey }: PageComponentProps) {
  const [target, setTarget] = useState<FlowNotice>();
  const access = useProcessListAccess(noticeAccess);
  const canRetry = access.canList && access.can(noticeAccess.permissions.retry);
  const link = useInstanceLink(appNumber);
  const list = useListPageQuery({
    queryKey: runtimeKeys.notices,
    queryFn: runtimeApi.notices,
    enabled: active && access.canList,
  });
  const { selectedRowKeys, singleSelectedRecord, setSelectedRowKeys, clearSelection } =
    useListSelection(list.records, {
      ...list.selectionScope,
      blocked: list.selectionScope.blocked || !canRetry,
    });
  const selected = singleSelectedRecord?.status === 'FAILED' ? singleSelectedRecord : undefined;
  // 操作仅针对打开时的已选版本，选择失效后不能随查询恢复而重开。
  if (target && (target.id !== selected?.id || target.version !== selected.version)) {
    setTarget(undefined);
  }
  const columns: ColumnsType<FlowNotice> = [
    {
      title: '单据编号',
      dataIndex: 'number',
      width: 194,
      fixed: 'left',
      ellipsis: true,
      render: (number: string, row) => link(row.instanceId, number, row.currentNumber),
    },
    {
      title: '收件人',
      dataIndex: 'recipientName',
      width: 128,
      ellipsis: true,
      render: (name: string, row) => name || row.recipientId,
    },
    {
      title: '投递状态',
      dataIndex: 'status',
      width: 112,
      ellipsis: true,
      render: (status: NoticeStatus) => (
        <Tag color={status === 'FAILED' ? 'error' : status === 'SENT' ? 'success' : 'default'}>
          {noticeLabels[status]}
        </Tag>
      ),
    },
    { title: '尝试次数', dataIndex: 'attempts', width: 106, ellipsis: true },
    {
      title: '下次投递时间',
      dataIndex: 'nextTime',
      width: 174,
      ellipsis: true,
      render: (time: string, row) => (row.status === 'WAITING' ? time : undefined),
    },
    { title: '创建时间', dataIndex: 'createTime', width: 174, ellipsis: true },
    {
      title: '失败说明',
      key: 'failure',
      ellipsis: true,
      render: (_value: unknown, row) =>
        row.status === 'FAILED' ? '站内消息投递失败，请核对收件人状态及站内消息服务' : undefined,
    },
  ];
  return (
    <>
      <ListPage<FlowNotice>
        title="消息投递记录"
        columnSettingsKey={componentKey}
        loading={access.loading || isInitialQueryPending(list.query)}
        error={access.error ?? getBlockingQueryError(list.query)}
        onRetry={access.error ? () => void access.refetch() : list.onRefresh}
        total={access.canList ? list.total : 0}
        pageNum={list.pageNum}
        pageSize={list.pageSize}
        quickSearchPlaceholder="原单号/完整新单号/收件人"
        filterSummary={list.keyword ? `关键字：${list.keyword}` : undefined}
        onRefresh={list.onRefresh}
        onQuickSearch={list.onSearch}
        onPageChange={list.onPageChange}
        rowKey="id"
        columns={columns}
        expandedFilterFields={['status', 'recipientName']}
        columnFeatures={columnFeatures}
        {...list.columnQueryProps}
        dataSource={access.canList ? list.records : []}
        selectMode={canRetry ? 'checkbox' : undefined}
        selectedRowKeys={selectedRowKeys}
        onSelectChange={setSelectedRowKeys}
        isRowSelectable={(row) => row.status === 'FAILED'}
        toolbarActions={
          canRetry
            ? [
                {
                  key: 'retry',
                  label: '重试投递',
                  disabled: !selected || list.query.isFetching || !!list.query.error,
                  onClick: () => setTarget(selected),
                },
                { builtin: 'refresh' },
              ]
            : undefined
        }
      />
      {target && canRetry && !getBlockingQueryError(list.query) && (
        <ManagementDialog
          target={{ action: 'retry', record: target }}
          onClose={() => {
            setTarget(undefined);
            clearSelection();
          }}
        />
      )}
    </>
  );
}
