import { useState } from 'react';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { Button, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import AppModal from '@/domain/common/component/AppModal';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import ListTableShell from '@/domain/common/page/list/ListTableShell';
import { loginLogApi } from '@/domain/sys/monitor/loginLog/api';
import {
  eventTypeLabels,
  type LoginEventType,
  type LoginLogListVO,
} from '@/domain/sys/monitor/loginLog/types';

interface CurrentLoginLogModalProps {
  open: boolean;
  onClose: () => void;
}

const COLUMNS: ColumnsType<LoginLogListVO> = [
  {
    ellipsis: true,
    title: '发生时间',
    dataIndex: 'createTime',
    width: 180,
  },
  {
    ellipsis: true,
    title: '事件',
    dataIndex: 'eventType',
    width: 150,
    render: (eventType: LoginEventType) => eventTypeLabels[eventType] ?? eventType,
  },
  {
    ellipsis: true,
    title: '结果',
    dataIndex: 'success',
    width: 80,
    render: (success: boolean) =>
      success ? <Tag color="success">成功</Tag> : <Tag color="error">失败</Tag>,
  },
  {
    ellipsis: true,
    title: 'IP 地址',
    dataIndex: 'ip',
  },
];

export default function CurrentLoginLogModal({ open, onClose }: CurrentLoginLogModalProps) {
  const [pageNum, setPageNum] = useState(1);
  const [pageSize, setPageSize] = useState(10);
  const query = useQuery({
    queryKey: ['sys', 'monitor', 'login-log', 'current', pageNum, pageSize],
    queryFn: () => loginLogApi.currentListPage({ pageNum, pageSize }),
    enabled: open,
    placeholderData: keepPreviousData,
    meta: { errorPresentation: 'local-initial' },
  });
  const error = getBlockingQueryError(query);

  const closeModal = () => {
    setPageNum(1);
    onClose();
  };

  return (
    <AppModal
      title="登录日志（近7天）"
      open={open}
      width={760}
      bodyMode="fixed"
      className="sm-current-login-log-modal sm-current-audit-log-modal"
      onCancel={closeModal}
      footer={<Button onClick={closeModal}>关闭</Button>}
    >
      {error ? (
        <RequestErrorState error={error} onRetry={open ? () => void query.refetch() : undefined} />
      ) : (
        <ListTableShell
          total={query.data?.total ?? 0}
          pageNum={pageNum}
          pageSize={pageSize}
          onPageChange={(nextPageNum, nextPageSize) => {
            setPageNum(nextPageNum);
            setPageSize(nextPageSize);
          }}
          table={
            <Table
              className="sm-list-table sm-current-login-log-table"
              rowKey="id"
              size="small"
              loading={query.isPending || query.isPlaceholderData}
              columns={COLUMNS}
              // 翻页时只沿用总数，不能把上一页的日志展示成当前页记录。
              dataSource={query.isPlaceholderData ? [] : (query.data?.records ?? [])}
              pagination={false}
              sticky
              scroll={{ x: 620, y: 1 }}
            />
          }
        />
      )}
    </AppModal>
  );
}
