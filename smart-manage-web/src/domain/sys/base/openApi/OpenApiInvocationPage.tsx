import { getBlockingQueryError, resourcePollInterval } from '@/api/queryErrorFeedback';
import { Button, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useQuery } from '@tanstack/react-query';
import ListPage from '@/domain/common/page/list/ListPage';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';
import { createBillTabKey } from '@/domain/common/page/tab/tabKeys';
import { getRegisteredTabTitle } from '@/domain/common/registry/componentRegistry';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { openApiPlatformApi } from './api';
import { openApiInvocationAccess } from './permissions';
import { openApiQueryKeys } from './queryKeys';
import type { OpenApiInvocation } from './types';
import { invocationResultOptions } from './invocationPresentation';
import './OpenApiPage.css';

const columnFeatures: ListColumnFeatures = {
  requestTime: { label: '请求时间', filter: { type: 'date' }, sorter: true },
  applicationNumber: { label: '第三方系统', filter: { type: 'string' } },
  credentialKeyId: { label: 'Key ID', filter: { type: 'string' } },
  operationKey: { label: '操作标识', filter: { type: 'string' } },
  requestId: { label: 'Request ID', filter: { type: 'string' } },
  traceId: { label: 'Trace ID', filter: { type: 'string' } },
  clientIp: { label: '客户端 IP', filter: { type: 'string' } },
  resultType: { label: '结果', filter: { type: 'enum', options: invocationResultOptions } },
  resultCode: { label: '结果码', filter: { type: 'number' } },
  durationMs: { label: '耗时（ms）', filter: { type: 'number' }, sorter: true },
};

const OpenApiInvocationPage = (props: PageComponentProps) => {
  const addContentTab = useWorkbenchStore((state) => state.addContentTab);
  const list = useListPageQuery({
    queryKey: openApiQueryKeys.invocationList({}),
    queryFn: openApiPlatformApi.invocationList,
  });
  const stats = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: openApiQueryKeys.stats(),
    queryFn: openApiPlatformApi.invocationStats,
    refetchInterval: resourcePollInterval(props.active ? 60_000 : false),
  });
  const summary = stats.data?.summary ?? {};
  const columns: ColumnsType<OpenApiInvocation> = [
    {
      ellipsis: true,
      title: '请求时间',
      dataIndex: 'requestTime',
      width: 180,
      render: (value: string, record) => (
        <Button
          type="link"
          size="small"
          onClick={() =>
            addContentTab(props.appNumber, {
              key: createBillTabKey(componentKeys.openApiInvocationDetail, record.id),
              label: getRegisteredTabTitle(componentKeys.openApiInvocationDetail, 'EDIT'),
              closable: true,
              componentKey: componentKeys.openApiInvocationDetail,
              pageType: 'EDIT',
              operationType: OperationType.VIEW,
              billId: record.id,
              // 调用日志按请求时间分区，详情必须同时保留日志 ID 和分区时间。
              context: { requestTime: record.requestTime },
            })
          }
        >
          {value}
        </Button>
      ),
    },
    {
      ellipsis: true,
      title: '第三方系统',
      dataIndex: 'applicationNumber',
      width: 170,
      render: (value) => value ?? '未知',
    },
    { ellipsis: true, title: 'Key ID', dataIndex: 'credentialKeyId', width: 230 },
    {
      ellipsis: true,
      title: '操作标识',
      dataIndex: 'operationKey',
      width: 280,
      render: (value) => value ?? '未知',
    },
    { ellipsis: true, title: 'Request ID', dataIndex: 'requestId', width: 230 },
    { ellipsis: true, title: 'Trace ID', dataIndex: 'traceId', width: 230 },
    { ellipsis: true, title: '客户端 IP', dataIndex: 'clientIp', width: 150 },
    {
      ellipsis: true,
      title: '结果',
      dataIndex: 'resultType',
      width: 120,
      render: (value: string) => (
        <Tag
          color={
            value === 'SUCCESS' ? 'success' : value === 'BUSINESS_FAILED' ? 'warning' : 'error'
          }
        >
          {invocationResultOptions.find((option) => option.value === value)?.label ?? value}
        </Tag>
      ),
    },
    { ellipsis: true, title: '结果码', dataIndex: 'resultCode', width: 100 },
    {
      ellipsis: true,
      title: '耗时',
      dataIndex: 'durationMs',
      width: 100,
      render: (value) => `${value} ms`,
    },
    { ellipsis: true, title: '请求字节', dataIndex: 'requestBytes', width: 110 },
    { ellipsis: true, title: '响应字节', dataIndex: 'responseBytes', width: 110 },
    { title: '错误信息', dataIndex: 'errorMessage', ellipsis: true },
  ];
  return (
    <ListPage<OpenApiInvocation>
      {...props}
      title="调用监控"
      access={openApiInvocationAccess}
      loading={list.query.isLoading || stats.isLoading}
      error={(getBlockingQueryError(list.query) ?? getBlockingQueryError(stats)) as Error | null}
      onRetry={() => Promise.all([list.query.refetch(), stats.refetch()])}
      total={list.total}
      pageNum={list.pageNum}
      pageSize={list.pageSize}
      tableNotice={
        stats.data
          ? {
              key: 'openapi-invocation-summary',
              title: (
                <div className="sm-openapi-stats">
                  <span>近 24 小时调用：{Number(summary.total_count ?? 0)}</span>
                  <span>成功：{Number(summary.success_count ?? 0)}</span>
                  <span>平均耗时：{Number(summary.average_duration_ms ?? 0)} ms</span>
                  <span>活跃应用：{Number(summary.application_count ?? 0)}</span>
                </div>
              ),
            }
          : undefined
      }
      columnFeatures={columnFeatures}
      {...list.columnQueryProps}
      expandedFilterFields={['requestTime', 'applicationNumber', 'resultType']}
      onRefresh={() => Promise.all([list.onRefresh(), stats.refetch()])}
      quickSearchPlaceholder="Request ID / Trace ID"
      onQuickSearch={list.onSearch}
      onPageChange={list.onPageChange}
      rowKey="id"
      columns={columns}
      dataSource={list.records}
    />
  );
};

export default OpenApiInvocationPage;
