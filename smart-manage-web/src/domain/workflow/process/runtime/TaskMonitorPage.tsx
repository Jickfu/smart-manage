import { useState } from 'react';
import { Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useProcessListAccess } from '../useProcessListAccess';
import ListPage from '@/domain/common/page/list/ListPage';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';
import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import type { PageComponentProps } from '@/domain/common/page/types';
import { runtimeApi, runtimeKeys } from './api';
import ManagementDialog from './ManagementDialog';
import { monitorAccess } from './monitor/permissions';
import { taskLabels } from './presentation';
import type { FlowTask, TaskStatus } from './types';
import { useInstanceLink } from './useInstanceLink';

const columnFeatures: ListColumnFeatures = {
  number: { label: '单据编号', filter: { type: 'string' }, sorter: true },
  nodeName: { label: '节点', filter: { type: 'string' }, sorter: true },
  applicantName: { label: '申请人', filter: { type: 'string' }, sorter: true },
  assigneeName: { label: '办理人', filter: { type: 'string' }, sorter: true },
  status: {
    label: '任务状态',
    filter: {
      type: 'enum',
      options: Object.entries(taskLabels).map(([value, label]) => ({ value, label })),
    },
    sorter: true,
  },
  createTime: { label: '创建时间', filter: { type: 'date' }, sorter: true },
};

export default function TaskMonitorPage({ appNumber, active, componentKey }: PageComponentProps) {
  const [target, setTarget] = useState<FlowTask>();
  const access = useProcessListAccess(monitorAccess);
  const canReassign = access.canList && access.can(monitorAccess.permissions.reassign);
  const link = useInstanceLink(appNumber);
  const list = useListPageQuery({
    queryKey: runtimeKeys.monitor,
    queryFn: runtimeApi.monitor,
    enabled: active && access.canList,
  });
  const { selectedRowKeys, singleSelectedRecord, setSelectedRowKeys, clearSelection } =
    useListSelection(list.records, {
      ...list.selectionScope,
      blocked: list.selectionScope.blocked || !canReassign,
    });
  const selected = singleSelectedRecord?.status === 'TODO' ? singleSelectedRecord : undefined;
  // 操作仅针对打开时的已选版本，选择失效后不能随查询恢复而重开。
  if (target && (target.id !== selected?.id || target.version !== selected.version)) {
    setTarget(undefined);
  }
  const columns: ColumnsType<FlowTask> = [
    {
      title: '单据编号',
      dataIndex: 'number',
      width: 194,
      fixed: 'left',
      ellipsis: true,
      render: (number: string, row) => link(row.instanceId, number, row.currentNumber),
    },
    { title: '节点', dataIndex: 'nodeName', ellipsis: true },
    { title: '申请人', dataIndex: 'applicantName', width: 112, ellipsis: true },
    {
      title: '办理人',
      dataIndex: 'assigneeName',
      width: 132,
      ellipsis: true,
      render: (name?: string) => name || '未分配',
    },
    {
      title: '任务状态',
      dataIndex: 'status',
      width: 110,
      ellipsis: true,
      render: (status: TaskStatus) => (
        <Tag color={status === 'TODO' ? 'processing' : status === 'DONE' ? 'success' : 'default'}>
          {taskLabels[status]}
        </Tag>
      ),
    },
    { title: '创建时间', dataIndex: 'createTime', width: 176, ellipsis: true },
    { title: '任务 ID', dataIndex: 'id', width: 210, ellipsis: true },
  ];
  return (
    <>
      <ListPage<FlowTask>
        title="任务监控"
        columnSettingsKey={componentKey}
        loading={access.loading || isInitialQueryPending(list.query)}
        error={access.error ?? getBlockingQueryError(list.query)}
        onRetry={access.error ? () => void access.refetch() : list.onRefresh}
        total={access.canList ? list.total : 0}
        pageNum={list.pageNum}
        pageSize={list.pageSize}
        quickSearchPlaceholder="原单号/完整新单号/节点/申请人"
        filterSummary={list.keyword ? `关键字：${list.keyword}` : undefined}
        onRefresh={list.onRefresh}
        onQuickSearch={list.onSearch}
        onPageChange={list.onPageChange}
        rowKey="id"
        columns={columns}
        expandedFilterFields={['status', 'assigneeName']}
        columnFeatures={columnFeatures}
        {...list.columnQueryProps}
        dataSource={access.canList ? list.records : []}
        selectMode={canReassign ? 'checkbox' : undefined}
        selectedRowKeys={selectedRowKeys}
        onSelectChange={setSelectedRowKeys}
        isRowSelectable={(row) => row.status === 'TODO'}
        toolbarActions={
          canReassign
            ? [
                {
                  key: 'reassign',
                  label: '改派',
                  disabled: !selected || list.query.isFetching || !!list.query.error,
                  onClick: () => setTarget(selected),
                },
                { builtin: 'refresh' },
              ]
            : undefined
        }
      />
      {target && canReassign && !getBlockingQueryError(list.query) && (
        <ManagementDialog
          target={{ action: 'reassign', record: target }}
          onClose={() => {
            setTarget(undefined);
            clearSelection();
          }}
        />
      )}
    </>
  );
}
