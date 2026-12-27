import { getBlockingQueryError, resourcePollInterval } from '@/api/queryErrorFeedback';
import { getErrorPresentation } from '@/api/errorPresentation';
import { useState } from 'react';
import { Button, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useQuery } from '@tanstack/react-query';
import ListPage from '@/domain/common/page/list/ListPage';
import { ListFilterField } from '@/domain/common/page/list/ListFilterFields';
import { RequestErrorDescription } from '@/domain/common/component/RequestErrorState';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';
import { initialLogDateFilters } from '../../logTime';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { openApiPlatformApi } from '../api';
import { openApiInvocationAccess } from '../permissions';
import { openApiQueryKeys } from '../queryKeys';
import type { OpenApiInvocation } from '../types';
import { invocationResultOptions } from './invocationPresentation';
import '../OpenApiPage.css';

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
  // 每次显式跳转重置上一轮搜索与分页；工作台普通激活保留已清除的范围和时间筛选。
  return <InvocationList key={props.context?.revision} {...props} />;
};

function InvocationList(props: PageComponentProps) {
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const [scope, setScope] = useState<{ applicationId?: string; operationKey?: string }>(() => {
    if (props.context?.applicationId) return { applicationId: props.context.applicationId };
    if (props.context?.operationKey) return { operationKey: props.context.operationKey };
    return {};
  });
  const list = useListPageQuery({
    queryKey: openApiQueryKeys.invocationList(scope),
    queryFn: (form) => openApiPlatformApi.invocationList({ ...form, ...scope }),
    initialColumnFilters: () => initialLogDateFilters('requestTime'),
  });
  const stats = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: openApiQueryKeys.stats(),
    queryFn: openApiPlatformApi.invocationStats,
    refetchInterval: resourcePollInterval(props.active ? 60_000 : false),
  });
  const statsError = getBlockingQueryError(stats);
  const summary = stats.data?.summary;
  const scopeValue = scope.applicationId ?? scope.operationKey;
  const scopeLabel = `${scope.applicationId ? '第三方应用' : 'API'}：${props.context?.scopeLabel ?? scopeValue}`;
  // 展开过滤时公共栏会收起摘要；两个位置共用可移除范围，长名称只省略文字。
  const scopeTag = scopeValue && (
    <Tag
      className="sm-list-filter-summary-tag sm-openapi-scope"
      closable={{ 'aria-label': '移除关联范围' }}
      onClose={(event) => {
        event.preventDefault();
        setScope({});
        list.resetPage();
      }}
    >
      <span title={scopeLabel}>{scopeLabel}</span>
    </Tag>
  );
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
            openBillTab(
              props.appNumber,
              componentKeys.openApiInvocationDetail,
              record.id,
              OperationType.VIEW,
              { requestTime: record.requestTime },
            )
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
      loading={list.query.isLoading}
      error={getBlockingQueryError(list.query)}
      onRetry={() => list.query.refetch()}
      total={list.total}
      pageNum={list.pageNum}
      pageSize={list.pageSize}
      filterSummary={scopeTag}
      filterContent={scopeTag && <ListFilterField label="关联范围">{scopeTag}</ListFilterField>}
      tableNotice={{
        key: 'openapi-invocation-summary',
        type: statsError ? getErrorPresentation(statsError).type : 'info',
        title: statsError ? (
          <>
            全局统计加载失败。
            <RequestErrorDescription error={statsError} />
            <Button
              type="link"
              size="small"
              loading={stats.isFetching}
              onClick={() => void stats.refetch()}
            >
              重试统计
            </Button>
          </>
        ) : summary ? (
          <div className="sm-openapi-stats">
            <span>全局近 24 小时调用：{Number(summary.total_count)}</span>
            <span>成功：{Number(summary.success_count)}</span>
            <span>平均耗时：{Number(summary.average_duration_ms)} ms</span>
            <span>活跃应用：{Number(summary.application_count)}</span>
          </div>
        ) : (
          '正在加载全局近 24 小时统计…'
        ),
      }}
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
}

export default OpenApiInvocationPage;
