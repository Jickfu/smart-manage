import { useState } from 'react';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { Button, Table, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import AppModal from '@/domain/common/component/AppModal';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import ListTableShell from '@/domain/common/page/list/ListTableShell';
import { operateLogApi } from '@/domain/sys/monitor/operateLog/api';
import type { OperateLogListVO } from '@/domain/sys/monitor/operateLog/types';

interface CurrentOperateLogModalProps {
  open: boolean;
  onClose: () => void;
}

const COLUMNS: ColumnsType<OperateLogListVO> = [
  { ellipsis: true, title: '发生时间', dataIndex: 'createTime', width: 180 },
  {
    ellipsis: true,
    title: '操作',
    dataIndex: 'bizName',
    width: 180,
    render: (value) => value || '-',
  },
  {
    ellipsis: true,
    title: '结果',
    dataIndex: 'success',
    width: 80,
    render: (success: boolean) =>
      success ? <Tag color="success">成功</Tag> : <Tag color="error">失败</Tag>,
  },
  { ellipsis: true, title: '耗时(ms)', dataIndex: 'durationMs', width: 100 },
  { ellipsis: true, title: 'IP 地址', dataIndex: 'ip' },
];

export default function CurrentOperateLogModal({ open, onClose }: CurrentOperateLogModalProps) {
  const [pageNum, setPageNum] = useState(1);
  const [pageSize, setPageSize] = useState(10);
  const query = useQuery({
    queryKey: ['sys', 'monitor', 'operate-log', 'current', pageNum, pageSize],
    queryFn: () => operateLogApi.currentListPage({ pageNum, pageSize }),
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
      title="操作日志（近7天）"
      open={open}
      width={840}
      bodyMode="fixed"
      className="sm-current-audit-log-modal"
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
              className="sm-list-table"
              rowKey="id"
              size="small"
              loading={query.isPending || query.isPlaceholderData}
              columns={COLUMNS}
              // 翻页时只沿用总数，不能把上一页的日志展示成当前页记录。
              dataSource={query.isPlaceholderData ? [] : (query.data?.records ?? [])}
              pagination={false}
              sticky
              scroll={{ x: 720, y: 1 }}
            />
          }
        />
      )}
    </AppModal>
  );
}
