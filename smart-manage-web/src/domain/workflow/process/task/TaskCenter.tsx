import { useUserStore } from '@/stores/user';
import { useState } from 'react';
import { Button, Empty, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import ListPage from '@/domain/common/page/list/ListPage';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import type { DomainViewProps } from '@/domain/common/registry/domainExtensions';
import { runtimeApi, runtimeKeys } from '../runtime/api';
import { documentNumberLabel, taskLabels } from '../runtime/presentation';
import type { FlowTask, TaskStatus, TaskTab } from '../runtime/types';
import ApprovalView from './ApprovalView';

const titles = { TODO: '待处理', DONE: '已处理', STARTED: '我发起的' };
const startedFeatures: ListColumnFeatures = {
  number: { label: '单据编号', filter: { type: 'string' }, sorter: true },
  applicantName: { label: '申请人', filter: { type: 'string' }, sorter: true },
  createTime: { label: '创建时间', filter: { type: 'date' }, sorter: true },
};
const taskFeatures: ListColumnFeatures = {
  ...startedFeatures,
  nodeName: { label: '节点', filter: { type: 'string' }, sorter: true },
};
export default function TaskCenter({ active, context, onDirtyChange }: DomainViewProps) {
  const tab: TaskTab =
    context?.category === 'task-completed'
      ? 'DONE'
      : context?.category === 'task-started'
        ? 'STARTED'
        : 'TODO';
  const [selection, setSelected] = useState<{
    instanceId: string;
    taskId: string;
    listRevision?: string;
  }>();
  const selected = selection?.listRevision === context?.listRevision ? selection : undefined;
  // 个人消息中心允许无组织会话，工作流任务仍要求有效任职。
  const hasOrganization = useUserStore((state) => Boolean(state.userInfo?.currentOrgId));
  const list = useListPageQuery({
    queryKey: runtimeKeys.mine(tab),
    queryFn: (params) => runtimeApi.mine(tab, params),
    enabled: hasOrganization && active && !selected,
  });
  const columns: ColumnsType<FlowTask> = [
    {
      title: '单据编号',
      dataIndex: 'number',
      width: 204,
      fixed: 'left',
      ellipsis: true,
      render: (number: string, row) => (
        <Button
          type="link"
          title={documentNumberLabel(number, row.currentNumber) || row.instanceId}
          size="small"
          onClick={() =>
            setSelected({
              instanceId: row.instanceId,
              taskId: row.id,
              listRevision: context?.listRevision,
            })
          }
        >
          {documentNumberLabel(number, row.currentNumber) || row.instanceId}
        </Button>
      ),
    },
    { title: '申请人', dataIndex: 'applicantName', width: 120, ellipsis: true },
    { title: '节点', dataIndex: 'nodeName', ellipsis: true },
    {
      title: tab === 'STARTED' ? '流程状态' : '任务状态',
      dataIndex: 'status',
      width: 110,
      ellipsis: true,
      render: (value: TaskStatus) => (
        <Tag color={value === 'TODO' ? 'processing' : 'default'}>
          {tab === 'STARTED' ? (value === 'TODO' ? '未结束' : '已结束') : taskLabels[value]}
        </Tag>
      ),
    },
    { title: '创建时间', dataIndex: 'createTime', width: 176, ellipsis: true },
  ];
  if (selected)
    return (
      <ApprovalView
        key={selected.instanceId}
        resourceId={selected.instanceId}
        context={{ tab, ...(selected.taskId ? { taskId: selected.taskId } : {}) }}
        active={active}
        onDirtyChange={onDirtyChange}
        onBack={() => setSelected(undefined)}
      />
    );
  if (!hasOrganization)
    return <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无可用的任职组织" />;
  return (
    <ListPage<FlowTask>
      title={titles[tab]}
      rowKey="id"
      columns={columns}
      columnSettingsKey={`workflow/process/task/${tab}`}
      loading={list.query.isLoading}
      error={getBlockingQueryError(list.query)}
      onRetry={list.onRefresh}
      onRefresh={list.onRefresh}
      dataSource={list.records}
      total={list.total}
      pageNum={list.pageNum}
      pageSize={list.pageSize}
      onQuickSearch={list.onSearch}
      quickSearchPlaceholder={
        tab === 'STARTED' ? '原单号/完整新单号/流程名称/申请人' : '原单号/完整新单号/节点/申请人'
      }
      filterSummary={list.keyword ? `关键字：${list.keyword}` : undefined}
      expandedFilterFields={['createTime', 'applicantName']}
      columnFeatures={tab === 'STARTED' ? startedFeatures : taskFeatures}
      {...list.columnQueryProps}
      onPageChange={list.onPageChange}
    />
  );
}
