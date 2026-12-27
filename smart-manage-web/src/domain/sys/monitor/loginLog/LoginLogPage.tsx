import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { Button, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import AuditLogFilter, { AuditLogTimeSummary } from '../common/AuditLogFilter';
import { useAuditLogListQuery } from '../common/useAuditLogListQuery';
import ListPage from '@/domain/common/page/list/ListPage';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { loginLogApi } from './api';
import { loginLogQueryKeys } from './queryKeys';
import { eventTypeLabels, type LoginEventType, type LoginLogListVO } from './types';
import { loginLogAccess } from './permissions';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { AuditTraceCell } from '../common/AuditTraceCell';

const LOGIN_LOG_DETAIL_KEY = 'sys/monitor/login-log/detail';

const eventTypeOptions = Object.entries(eventTypeLabels).map(([value, label]) => ({
  value,
  label,
}));

const columnFeatures: ListColumnFeatures = {
  id: { label: '日志 ID', filter: { type: 'number' }, sorter: true },
  username: { label: '登录标识', filter: { type: 'string' } },
  nickname: { label: '昵称', filter: { type: 'string' } },
  eventType: { label: '事件', filter: { type: 'enum', options: eventTypeOptions } },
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
  ip: { label: 'IP 地址', filter: { type: 'string' } },
  createTime: { label: '发生时间', filter: { type: 'date' }, sorter: true },
  traceId: { label: 'Trace ID', filter: { type: 'string', defaultOperator: 'EQ' } },
};

const LoginLogPage = (props: PageComponentProps) => (
  <LoginLogList key={props.context?.revision} {...props} />
);

const LoginLogList = (props: PageComponentProps) => {
  const canView = usePermissionAccess(loginLogAccess.prefix).can(loginLogAccess.permissions.detail);
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const list = useAuditLogListQuery({
    context: props.context,
    queryKey: loginLogQueryKeys.list,
    queryFn: loginLogApi.listPage,
    startField: 'beginTime',
  });

  const columns: ColumnsType<LoginLogListVO> = [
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
              openBillTab(props.appNumber, LOGIN_LOG_DETAIL_KEY, record.id, OperationType.VIEW, {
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
    { ellipsis: true, title: '登录标识', dataIndex: 'username', width: 180 },
    { ellipsis: true, title: '昵称', dataIndex: 'nickname' },
    {
      ellipsis: true,
      title: '事件',
      dataIndex: 'eventType',
      width: 130,
      render: (value: LoginEventType) => eventTypeLabels[value] ?? value,
    },
    {
      ellipsis: true,
      title: '结果',
      dataIndex: 'success',
      width: 80,
      render: (value: boolean) =>
        value ? <Tag color="success">成功</Tag> : <Tag color="error">失败</Tag>,
    },
    { ellipsis: true, title: 'IP 地址', dataIndex: 'ip', width: 150 },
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
    <ListPage<LoginLogListVO>
      {...props}
      title="登录日志"
      loading={list.query.isLoading}
      error={getBlockingQueryError(list.query)}
      onRetry={list.onRefresh}
      total={list.total}
      pageNum={list.pageNum}
      pageSize={list.pageSize}
      quickSearchPlaceholder="搜索用户名、邮箱、昵称或 IP"
      expandedFilterFields={['success', 'eventType']}
      filterSummary={<AuditLogTimeSummary label="发生时间" {...list.timeFilterProps} />}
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

export default LoginLogPage;
