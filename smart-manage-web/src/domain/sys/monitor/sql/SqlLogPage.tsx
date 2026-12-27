import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { Button, Tag, Typography } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import AuditLogFilter, { AuditLogTimeSummary } from '../common/AuditLogFilter';
import { useAuditLogListQuery } from '../common/useAuditLogListQuery';
import ListPage from '@/domain/common/page/list/ListPage';
import type { PageComponentProps } from '@/domain/common/page/types';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { OperationType } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { sqlApi } from './api';
import { sqlQueryKeys } from './queryKeys';
import type { SqlLogListItem } from './types';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';

const DETAIL_KEY = componentKeys.sqlLogDetail;
const columnFeatures: ListColumnFeatures = {
  requestId: { label: '请求标识', filter: { type: 'string' } },
  id: { label: '日志 ID', filter: { type: 'number' }, sorter: true },
  sqlText: { label: 'SQL', filter: { type: 'string' } },
  resultType: {
    label: '结果',
    filter: {
      type: 'enum',
      options: ['QUERY', 'DML', 'DDL', 'ERROR'].map((value) => ({ label: value, value })),
    },
  },
  rowCount: { label: '行数', filter: { type: 'number' }, sorter: true },
  executeDuration: { label: '耗时', filter: { type: 'number' }, sorter: true },
  createName: { label: '执行人', filter: { type: 'string' } },
  createIp: { label: 'IP', filter: { type: 'string' } },
  createTime: { label: '执行时间', filter: { type: 'date' }, sorter: true },
};

export default function SqlLogPage(props: PageComponentProps) {
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const list = useAuditLogListQuery({
    queryKey: sqlQueryKeys.logList,
    queryFn: sqlApi.listPage,
    startField: 'startTime',
  });

  const columns: ColumnsType<SqlLogListItem> = [
    {
      ellipsis: true,
      title: '日志 ID',
      dataIndex: 'id',
      width: 210,
      fixed: 'left',
      render: (value: string, record) => (
        <Button
          type="link"
          size="small"
          onClick={() =>
            openBillTab(props.appNumber, DETAIL_KEY, record.id, OperationType.VIEW, {
              createTime: record.createTime,
            })
          }
        >
          {value}
        </Button>
      ),
    },
    {
      title: 'SQL',
      dataIndex: 'sqlText',
      ellipsis: true,
      render: (value: string, record) => (
        <Typography.Text code>
          {value}
          {record.sqlPreviewTruncated ? '…' : ''}
        </Typography.Text>
      ),
    },
    {
      ellipsis: true,
      title: '结果',
      dataIndex: 'resultType',
      width: 100,
      render: (value) => <Tag color={value === 'ERROR' ? 'error' : 'success'}>{value}</Tag>,
    },
    { ellipsis: true, title: '行数', dataIndex: 'rowCount', width: 90 },
    {
      ellipsis: true,
      title: '耗时',
      dataIndex: 'executeDuration',
      width: 100,
      render: (value) => `${value} ms`,
    },
    { ellipsis: true, title: '请求标识', dataIndex: 'requestId', width: 300 },
    { ellipsis: true, title: '执行人', dataIndex: 'createName', width: 130 },
    { ellipsis: true, title: 'IP', dataIndex: 'createIp', width: 140 },
    { ellipsis: true, title: '执行时间', dataIndex: 'createTime', width: 180 },
  ];
  return (
    <ListPage<SqlLogListItem>
      {...props}
      title="SQL 执行记录"
      loading={list.query.isLoading}
      error={getBlockingQueryError(list.query)}
      onRetry={list.onRefresh}
      total={list.total}
      pageNum={list.pageNum}
      pageSize={list.pageSize}
      quickSearchPlaceholder="搜索 SQL 文本"
      expandedFilterFields={['resultType']}
      filterSummary={<AuditLogTimeSummary label="执行时间" {...list.timeFilterProps} />}
      filterContent={<AuditLogFilter label="执行时间" {...list.timeFilterProps} />}
      onQuickSearch={list.onSearch}
      onPageChange={list.onPageChange}
      onRefresh={list.onRefresh}
      rowKey="id"
      columns={columns}
      columnFeatures={columnFeatures}
      {...list.columnQueryProps}
      dataSource={list.records}
    />
  );
}
