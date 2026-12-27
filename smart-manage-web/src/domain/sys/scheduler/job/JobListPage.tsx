import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useState } from 'react';
import { SchedulerScopeTree } from '../common/SchedulerScopeTree';
import { parseSchedulerScope, resolveSchedulerScopeKey } from '../common/schedulerScope';
import { executionQueryKeys } from '../execution/queryKeys';
import { useExecutionNavigation } from '../execution/useExecutionNavigation';
import { Button, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { getBatchLimitNotice } from '@/domain/common/page/command/batchLimit';
import ListPage from '@/domain/common/page/list/ListPage';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import { useWorkbenchStore } from '@/stores/workbench';
import { jobApi } from './api';
import { jobAccess } from './permissions';
import { jobQueryKeys } from './queryKeys';
import type { JobCommand, JobStatus, JobVO } from './types';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';

const EDIT_KEY = componentKeys.schedulerJobEdit;

type JobListCommand =
  | { type: 'delete' | 'trigger'; job: JobCommand }
  | { type: 'pause' | 'resume'; jobs: JobCommand[] }
  | { type: 'sync' };

const columnFeatures: ListColumnFeatures = {
  number: { label: '任务编码', filter: { type: 'string' }, sorter: true },
  jobName: { label: '任务名称', filter: { type: 'string' }, sorter: true },
  appName: { label: '所属应用', filter: { type: 'string' } },
  cronExpression: { label: 'Cron 表达式', filter: { type: 'string' } },
  status: {
    label: '状态',
    filter: {
      type: 'enum',
      options: [
        { label: '已启用', value: 'ENABLED' },
        { label: '已暂停', value: 'PAUSED' },
      ],
    },
    sorter: true,
  },
  jobClassName: { label: '执行类', filter: { type: 'string' } },
};

const JobListPage = (props: PageComponentProps) => {
  const { can } = usePermissionAccess(jobAccess.prefix);
  const canView = can(jobAccess.permissions.detail);
  // 保存权限还用于 Cron 预览，单独取得该权限并不允许普通用户修改或执行任务。
  const canManage = useUserStore(selectIsAdministrator) && can(jobAccess.permissions.save);
  const feedback = useOperationFeedback();
  const confirmOperation = useOperationConfirm();
  const [selectedKey, setScopeKey] = useState('all');
  const catalogQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: jobQueryKeys.catalog(),
    queryFn: jobApi.catalog,
  });
  const scopeKey = resolveSchedulerScopeKey(selectedKey, catalogQuery.data);
  const scope = parseSchedulerScope(scopeKey);
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const openAddNewTab = useWorkbenchStore((state) => state.openAddNewTab);
  const openExecutions = useExecutionNavigation(props.appNumber, props.active);
  const queryClient = useQueryClient();
  const list = useListPageQuery({
    queryKey: jobQueryKeys.list(scope),
    queryFn: (params) => jobApi.listPage({ ...params, ...scope }),
  });
  const {
    selectedRowKeys,
    setSelectedRowKeys,
    selectedRecords,
    singleSelectedRecord: selected,
  } = useListSelection(list.records, list.selectionScope);
  const batchLimitNotice = getBatchLimitNotice(selectedRecords.length, 100, '暂停或恢复任务');
  const commandMutation = useCommandMutation({
    mutationFn: (command: JobListCommand) => {
      if (command.type === 'sync') return jobApi.syncAll();
      if ('jobs' in command) return jobApi[command.type](command.jobs);
      return command.type === 'trigger'
        ? jobApi.trigger(command.job.id)
        : jobApi.delete(command.job.id, command.job.version);
    },
    onSuccess: async (_, command) => {
      setSelectedRowKeys([]);
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: jobQueryKeys.all }),
        command.type === 'delete' &&
          queryClient.invalidateQueries({ queryKey: executionQueryKeys.catalog() }),
      ]);
      feedback.success(
        {
          delete: '删除成功',
          pause: '暂停成功',
          resume: '恢复成功',
          trigger: '触发成功',
          sync: '同步成功',
        }[command.type],
      );
    },
  });
  const columns: ColumnsType<JobVO> = [
    {
      ellipsis: true,
      title: '任务编码',
      dataIndex: 'number',
      width: 180,
      fixed: 'left',
      render: (value: string, record) =>
        canView ? (
          <Button
            type="link"
            size="small"
            onClick={() =>
              openBillTab(
                props.appNumber,
                EDIT_KEY,
                record.id,
                canManage ? OperationType.EDIT : OperationType.VIEW,
              )
            }
          >
            {value}
          </Button>
        ) : (
          value
        ),
    },
    { ellipsis: true, title: '任务名称', dataIndex: 'jobName', width: 180 },
    { ellipsis: true, title: '所属应用', dataIndex: 'appName', width: 160 },
    { ellipsis: true, title: 'Cron 表达式', dataIndex: 'cronExpression', width: 180 },
    {
      ellipsis: true,
      title: '状态',
      dataIndex: 'status',
      width: 100,
      render: (value: JobStatus) =>
        value === 'ENABLED' ? <Tag color="success">已启用</Tag> : <Tag>已暂停</Tag>,
    },
    { ellipsis: true, title: '上次执行时间', dataIndex: 'lastExecuteTime', width: 180 },
    { ellipsis: true, title: '上次执行结果', dataIndex: 'lastExecuteStatus', width: 120 },
    { title: '执行类', dataIndex: 'jobClassName', ellipsis: true },
  ];

  const runBatch = (type: 'pause' | 'resume') => {
    if (batchLimitNotice || !selectedRecords.length) return;
    commandMutation.mutate({
      type,
      jobs: selectedRecords.map(({ id, version }) => ({ id, version })),
    });
  };
  const confirmCommand = (command: 'delete' | 'trigger', title: string) => {
    if (!selected) return;
    // 列表后台刷新不能改变确认框指向的任务及其版本。
    const job = { id: selected.id, version: selected.version };
    void confirmOperation({
      type: command === 'delete' ? 'delete' : 'normal',
      title,
      description: `${selected.appName} / ${selected.jobName}`,
      confirmText: command === 'delete' ? '删除' : '确定',
      onConfirm: () => commandMutation.mutateAsync({ type: command, job }),
    });
  };

  return (
    <ListPage<JobVO>
      {...props}
      title="定时任务"
      access={jobAccess}
      tableNotice={canManage ? batchLimitNotice : undefined}
      loading={list.query.isLoading || catalogQuery.isLoading}
      error={
        (getBlockingQueryError(list.query) || getBlockingQueryError(catalogQuery)) as Error | null
      }
      onRetry={() => Promise.all([list.query.refetch(), catalogQuery.refetch()])}
      treePanel={
        <SchedulerScopeTree
          title="全部任务"
          nodes={catalogQuery.data}
          selectedKey={scopeKey}
          onSelect={(nextKey) => {
            setScopeKey(nextKey);
            list.resetPage();
            setSelectedRowKeys([]);
          }}
        />
      }
      total={list.total}
      pageNum={list.pageNum}
      pageSize={list.pageSize}
      quickSearchPlaceholder="搜索任务编码或名称"
      expandedFilterFields={['status']}
      onAddNew={canManage ? () => openAddNewTab(props.appNumber, EDIT_KEY) : undefined}
      toolbarActions={[
        ...(canManage
          ? [
              { builtin: 'add' as const },
              {
                key: 'pause',
                label: '暂停',
                permission: jobAccess.permissions.save,
                disabled:
                  Boolean(batchLimitNotice) ||
                  selectedRecords.length === 0 ||
                  selectedRecords.some((record) => record.status !== 'ENABLED'),
                loading: commandMutation.isPending,
                onClick: () => runBatch('pause'),
              },
              {
                key: 'resume',
                label: '恢复',
                permission: jobAccess.permissions.save,
                disabled:
                  Boolean(batchLimitNotice) ||
                  selectedRecords.length === 0 ||
                  selectedRecords.some((record) => record.status !== 'PAUSED'),
                loading: commandMutation.isPending,
                onClick: () => runBatch('resume'),
              },
              {
                key: 'trigger',
                label: '立即执行',
                permission: jobAccess.permissions.save,
                disabled: selectedRecords.length !== 1,
                loading: commandMutation.isPending,
                onClick: () => confirmCommand('trigger', '确认立即执行该任务？'),
              },
              {
                key: 'sync',
                label: '重新同步',
                permission: jobAccess.permissions.save,
                loading: commandMutation.isPending,
                onClick: () => commandMutation.mutate({ type: 'sync' }),
              },
            ]
          : []),
        ...(openExecutions
          ? [
              {
                key: 'executions',
                label: '执行记录',
                disabled: !selected,
                onClick: () => selected && openExecutions(selected.id),
              },
            ]
          : []),
        { builtin: 'refresh' },
        {
          key: 'delete',
          label: '删除',
          permission: jobAccess.permissions.delete,
          danger: true,
          disabled: selectedRecords.length !== 1 || selected?.isSystem,
          loading: commandMutation.isPending,
          onClick: () => confirmCommand('delete', '确认删除该任务？'),
        },
      ]}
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
      selectMode="checkbox"
      selectedRowKeys={selectedRowKeys}
      onSelectChange={setSelectedRowKeys}
    />
  );
};

export default JobListPage;
