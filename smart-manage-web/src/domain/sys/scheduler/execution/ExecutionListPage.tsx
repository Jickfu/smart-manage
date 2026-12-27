import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { initialLogDateFilters } from '../../logTime';
import { SchedulerScopeTree } from '../common/SchedulerScopeTree';
import { parseExecutionScope, resolveSchedulerScopeKey } from '../common/schedulerScope';
import { Button, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import ListPage from '@/domain/common/page/list/ListPage';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import type { PageComponentProps } from '@/domain/common/page/types';
import { OperationType } from '@/domain/common/page/types';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { useWorkbenchStore } from '@/stores/workbench';
import { executionApi } from './api';
import { executionAccess } from './permissions';
import { executionQueryKeys } from './queryKeys';
import {
  executionStatusLabels,
  executionStatusOptions,
  type ExecutionStatus,
  type ExecutionVO,
} from './types';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';

const DETAIL_KEY = componentKeys.schedulerExecutionDetail;

const statusColors: Record<ExecutionStatus, string> = {
  RUNNING: 'processing',
  SUCCESS: 'success',
  FAILED: 'error',
  SKIPPED: 'default',
  UNKNOWN: 'warning',
};

const columnFeatures: ListColumnFeatures = {
  id: { label: '实例 ID', filter: { type: 'number' } },
  jobName: { label: '任务名称', filter: { type: 'string' } },
  appName: { label: '所属应用', filter: { type: 'string' } },
  status: {
    label: '状态',
    filter: { type: 'enum', options: executionStatusOptions },
    sorter: true,
  },
  startTime: { label: '开始时间', filter: { type: 'date' }, sorter: true },
  endTime: { label: '结束时间', filter: { type: 'date' }, sorter: true },
  durationMs: { label: '耗时', filter: { type: 'number' }, sorter: true },
  traceId: { label: 'Trace ID', filter: { type: 'string' } },
  errorMessage: { label: '错误信息', filter: { type: 'string' } },
};

const ExecutionListPage = (props: PageComponentProps) => {
  // 显式跳转（包括再次查看同一任务）从第一页和默认时间范围开始，清除旧搜索与表头条件。
  return <ExecutionList key={props.context?.revision} {...props} />;
};

function ExecutionList(props: PageComponentProps) {
  const [selectedKey, setScopeKey] = useState(() =>
    props.context?.jobId ? `job:${props.context.jobId}` : 'all',
  );
  const catalogQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: executionQueryKeys.catalog(),
    queryFn: executionApi.catalog,
  });
  const scopeKey = resolveSchedulerScopeKey(selectedKey, catalogQuery.data);
  const scope = parseExecutionScope(scopeKey);
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const canView = usePermissionAccess(executionAccess.prefix).can(
    executionAccess.permissions.detail,
  );
  const list = useListPageQuery({
    queryKey: executionQueryKeys.list(scope),
    initialColumnFilters: () => initialLogDateFilters('startTime'),
    queryFn: (params) => executionApi.listPage({ ...params, ...scope }),
  });
  const columns: ColumnsType<ExecutionVO> = [
    {
      ellipsis: true,
      title: '实例 ID',
      dataIndex: 'id',
      width: 210,
      fixed: 'left',
      render: (id: string, record) =>
        canView ? (
          <Button
            type="link"
            size="small"
            onClick={() =>
              openBillTab(props.appNumber, DETAIL_KEY, id, OperationType.VIEW, {
                startTime: record.startTime,
              })
            }
          >
            {id}
          </Button>
        ) : (
          id
        ),
    },
    { ellipsis: true, title: '任务名称', dataIndex: 'jobName', width: 180 },
    { ellipsis: true, title: '所属应用', dataIndex: 'appName', width: 160 },
    {
      ellipsis: true,
      title: '状态',
      dataIndex: 'status',
      width: 100,
      render: (value: ExecutionStatus) => (
        <Tag color={statusColors[value]}>{executionStatusLabels[value]}</Tag>
      ),
    },
    { ellipsis: true, title: '开始时间', dataIndex: 'startTime', width: 180 },
    { ellipsis: true, title: '结束时间', dataIndex: 'endTime', width: 180 },
    {
      ellipsis: true,
      title: '耗时',
      dataIndex: 'durationMs',
      width: 110,
      render: (value?: number | null) => (value == null ? '-' : `${value} ms`),
    },
    { ellipsis: true, title: 'Trace ID', dataIndex: 'traceId', width: 300 },
    { title: '错误信息', dataIndex: 'errorMessage', ellipsis: true },
  ];

  return (
    <ListPage<ExecutionVO>
      {...props}
      title="执行记录"
      loading={list.query.isLoading || catalogQuery.isLoading}
      error={
        (getBlockingQueryError(list.query) || getBlockingQueryError(catalogQuery)) as Error | null
      }
      onRetry={() => Promise.all([list.query.refetch(), catalogQuery.refetch()])}
      treePanel={
        <SchedulerScopeTree
          title="全部执行记录"
          nodes={catalogQuery.data}
          selectedKey={scopeKey}
          onSelect={(nextKey) => {
            setScopeKey(nextKey);
            list.resetPage();
          }}
        />
      }
      total={list.total}
      pageNum={list.pageNum}
      pageSize={list.pageSize}
      quickSearchPlaceholder="搜索任务名称"
      expandedFilterFields={['status', 'startTime']}
      onRefresh={() => {
        void Promise.all([list.query.refetch(), catalogQuery.refetch()]);
      }}
      onQuickSearch={list.onSearch}
      onPageChange={list.onPageChange}
      rowKey="id"
      columns={columns}
      columnFeatures={columnFeatures}
      {...list.columnQueryProps}
      dataSource={list.records}
    />
  );
}

export default ExecutionListPage;
