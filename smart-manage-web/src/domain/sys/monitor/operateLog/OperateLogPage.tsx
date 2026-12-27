import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { Button, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import AuditLogFilter, { AuditLogTimeSummary } from '../common/AuditLogFilter';
import { useAuditLogListQuery } from '../common/useAuditLogListQuery';
import ListPage from '@/domain/common/page/list/ListPage';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { operateLogApi } from './api';
import { operateLogQueryKeys } from './queryKeys';
import type { OperateLogListVO } from './types';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';
import { operateLogAccess } from './permissions';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { AuditTraceCell } from '../common/AuditTraceCell';

const OPERATE_LOG_DETAIL_KEY = 'sys/monitor/operate-log/detail';

const columnFeatures: ListColumnFeatures = {
  id: { label: '日志 ID', filter: { type: 'number' }, sorter: true },
  bizName: { label: '业务名称', filter: { type: 'string' } },
  username: { label: '操作人', filter: { type: 'string' } },
  requestMethod: {
    label: '请求方式',
    filter: {
      type: 'enum',
      options: ['GET', 'POST', 'PUT', 'DELETE', 'PATCH'].map((value) => ({ value, label: value })),
    },
  },
  requestUri: { label: '请求 URI', filter: { type: 'string' } },
  success: {
    label: '结果',
    filter: {
      type: 'boolean',
      options: [
        { label: '成功', value: true },
        { label: '失败', value: false },
      ],
    },
  },
  durationMs: { label: '耗时', filter: { type: 'number' }, sorter: true },
  createTime: { label: '发生时间', filter: { type: 'date' }, sorter: true },
  traceId: { label: 'Trace ID', filter: { type: 'string', defaultOperator: 'EQ' } },
};

const OperateLogPage = (props: PageComponentProps) => (
  <OperateLogList key={props.context?.revision} {...props} />
);

const OperateLogList = (props: PageComponentProps) => {
  const canView = usePermissionAccess(operateLogAccess.prefix).can(
    operateLogAccess.permissions.detail,
  );
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const list = useAuditLogListQuery({
    context: props.context,
    queryKey: operateLogQueryKeys.list,
    queryFn: operateLogApi.listPage,
    startField: 'beginTime',
  });

  const columns: ColumnsType<OperateLogListVO> = [
    {
      ellipsis: true,
      title: '日志 ID',
      dataIndex: 'id',
      width: 210,
      fixed: 'left',
      render: (id: string, record) =>
        canView ? (
          <Button
            type="link"
            size="small"
            onClick={() =>
              openBillTab(props.appNumber, OPERATE_LOG_DETAIL_KEY, record.id, OperationType.VIEW, {
                createTime: record.createTime,
              })
            }
          >
            {id}
          </Button>
        ) : (
          id
        ),
    },
    { ellipsis: true, title: '业务名称', dataIndex: 'bizName' },
    { ellipsis: true, title: '操作人', dataIndex: 'username', width: 140 },
    { ellipsis: true, title: '请求方式', dataIndex: 'requestMethod', width: 90 },
    { ellipsis: true, title: '请求 URI', dataIndex: 'requestUri', width: 260 },
    {
      ellipsis: true,
      title: '结果',
      dataIndex: 'success',
      width: 80,
      render: (value: boolean) =>
        value ? <Tag color="success">成功</Tag> : <Tag color="error">失败</Tag>,
    },
    {
      ellipsis: true,
      title: '耗时',
      dataIndex: 'durationMs',
      width: 100,
      render: (value?: string) => (value ? `${value} ms` : '-'),
    },
    { ellipsis: true, title: '发生时间', dataIndex: 'createTime', width: 180 },
    {
      ellipsis: true,
      title: 'Trace ID',
      dataIndex: 'traceId',
      width: 260,
      render: (traceId?: string) => (
        <AuditTraceCell traceId={traceId} onLocate={list.locateTrace} />
      ),
    },
  ];

  return (
    <ListPage<OperateLogListVO>
      {...props}
      title="操作日志"
      loading={list.query.isLoading}
      error={getBlockingQueryError(list.query)}
      onRetry={list.onRefresh}
      total={list.total}
      pageNum={list.pageNum}
      pageSize={list.pageSize}
      quickSearchPlaceholder="搜索业务、用户、URI 或方法"
      expandedFilterFields={['success']}
      filterSummary={
        <>
          {list.keyword ? `关键字：${list.keyword}` : undefined}
          <AuditLogTimeSummary label="发生时间" {...list.timeFilterProps} />
        </>
      }
      filterContent={<AuditLogFilter label="发生时间" {...list.timeFilterProps} />}
      onQuickSearch={(value) => list.onSearch(value.trim())}
      onPageChange={list.onPageChange}
      onRefresh={list.onRefresh}
      rowKey="id"
      columns={columns}
      columnFeatures={columnFeatures}
      {...list.columnQueryProps}
      dataSource={list.records}
    />
  );
};

export default OperateLogPage;
