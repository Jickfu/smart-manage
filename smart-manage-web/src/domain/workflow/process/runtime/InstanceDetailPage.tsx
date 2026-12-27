import { useMemo, useState } from 'react';
import { Table } from 'antd';
import { useQuery } from '@tanstack/react-query';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import EditPage, { type EditField } from '@/domain/common/page/edit/EditPage';
import { editFormSection } from '@/domain/common/page/edit/editPageSection';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { createAccessDeniedError } from '@/domain/common/page/access/access';
import { OperationType, type PageComponentProps } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { runtimeApi, runtimeKeys } from './api';
import { instanceAccess } from './permissions';
import { actionLabel, documentNumberLabel, instanceLabel, taskLabels } from './presentation';
import ManagementDialog from './ManagementDialog';
import RuntimeGraph from './RuntimeGraph';
import type { Administration, FlowInstance, FlowTask, FlowLog, TaskStatus } from './types';

const fields: EditField[] = [
  { type: 'readonly', label: '单据编号', dataIndex: 'numberLabel' },
  { type: 'readonly', label: '流程名称', dataIndex: 'definitionName' },
  { type: 'readonly', label: '流程版本', dataIndex: 'publishedVersion' },
  { type: 'readonly', label: '方案标识', dataIndex: 'bindingId' },
  { type: 'readonly', label: '方案修订号', dataIndex: 'bindingRevision' },
  { type: 'readonly', label: '轮次', dataIndex: 'round' },
  { type: 'readonly', label: '申请人', dataIndex: 'applicantName' },
  { type: 'readonly', label: '状态', dataIndex: 'statusName' },
  { type: 'readonly', label: '当前节点', dataIndex: 'currentNodeName' },
  { type: 'readonly', label: '发起时间', dataIndex: 'createTime' },
  { type: 'readonly', label: '原因', dataIndex: 'reason', fullWidth: true },
  { type: 'readonly', label: '业务回执', dataIndex: 'receipt', fullWidth: true },
];

export default function InstanceDetailPage({
  billId,
  active,
  appNumber,
  tabKey,
}: PageComponentProps) {
  const [target, setTarget] = useState<{ action: Administration; record: FlowInstance }>();
  const controls = usePermissionAccess(instanceAccess.prefix);
  const query = useQuery({
    queryKey: runtimeKeys.detail(billId!),
    queryFn: () => runtimeApi.detail(billId!),
    enabled: active && Boolean(billId) && controls.can(instanceAccess.permissions.detail),
    meta: { errorPresentation: 'local-initial' },
  });
  const error =
    controls.error ??
    (!controls.loading && !controls.can(instanceAccess.permissions.detail)
      ? createAccessDeniedError('无权查看流程实例')
      : getBlockingQueryError(query));
  const record = error || controls.loading ? undefined : query.data;
  // 阻断后即使恢复到同一实例，也必须重新确认操作。
  if (
    target &&
    (target.record.id !== record?.id ||
      target.record.version !== record.version ||
      !controls.can(instanceAccess.permissions[target.action]))
  ) {
    setTarget(undefined);
  }
  const values = useMemo(
    () =>
      record
        ? {
            ...record,
            numberLabel: documentNumberLabel(record.number, record.currentNumber),
            statusName: instanceLabel(record),
          }
        : {},
    [record],
  );
  const management = (action: Administration, label: string) => {
    if (!record || record.status === 'ENDED' || !controls.can(instanceAccess.permissions[action])) {
      return [];
    }
    return [
      {
        key: action,
        label,
        danger: action === 'terminate',
        disabled: query.isFetching || !active,
        onClick: () => setTarget({ action, record }),
      },
    ];
  };
  return (
    <>
      <EditPage
        title="流程实例"
        initialValues={values}
        operationType={OperationType.VIEW}
        loading={controls.loading || isInitialQueryPending(query)}
        error={error}
        onRetry={() => {
          if (!active) return;
          if (!controls.can(instanceAccess.permissions.detail)) void controls.refetch();
          else if (query.isEnabled) void query.refetch();
        }}
        headerActions={[
          {
            key: 'refresh',
            label: '刷新',
            disabled: !query.isEnabled,
            onClick: () => {
              if (query.isEnabled) void query.refetch();
            },
            loading: query.isFetching,
          },
          ...(record?.status === 'SUSPENDED'
            ? management('resume', '恢复')
            : management('suspend', '挂起')),
          ...management('terminate', '终止'),
          { builtin: 'exit' },
        ]}
        onExit={() => useWorkbenchStore.getState().removeContentTab(appNumber, tabKey)}
        sections={[
          editFormSection('basic', '实例信息', fields),
          {
            key: 'graph',
            label: '本轮流程图',
            content: () => active && record && <RuntimeGraph detail={record} />,
          },
          {
            key: 'tasks',
            label: '办理任务',
            content: () => (
              <Table<FlowTask>
                rowKey="id"
                size="small"
                pagination={false}
                dataSource={record?.tasks || []}
                columns={[
                  { title: '节点', dataIndex: 'nodeName', width: 170, ellipsis: true },
                  {
                    title: '办理人',
                    dataIndex: 'assigneeName',
                    width: 120,
                    ellipsis: true,
                    render: (name?: string) => name || '未分配',
                  },
                  {
                    title: '状态',
                    dataIndex: 'status',
                    width: 95,
                    ellipsis: true,
                    render: (value: TaskStatus) => taskLabels[value],
                  },
                  { title: '创建时间', dataIndex: 'createTime', width: 180, ellipsis: true },
                  {
                    title: '办理结果',
                    dataIndex: 'approved',
                    ellipsis: true,
                    render: (approved: boolean | undefined, row) => {
                      if (row.status !== 'DONE') return undefined;
                      if (row.nodeType === 'manual') return '已完成';
                      return approved ? '同意' : '驳回';
                    },
                  },
                ]}
              />
            ),
          },
          {
            key: 'logs',
            label: '流转记录',
            content: () => (
              <Table<FlowLog>
                rowKey="id"
                size="small"
                pagination={false}
                dataSource={record?.logs || []}
                columns={[
                  { title: '时间', dataIndex: 'createTime', width: 180, ellipsis: true },
                  { title: '节点', dataIndex: 'nodeName', width: 170, ellipsis: true },
                  { title: '操作人', dataIndex: 'actorName', width: 120, ellipsis: true },
                  {
                    title: '动作',
                    dataIndex: 'action',
                    width: 160,
                    ellipsis: true,
                    render: (_value: unknown, log) => actionLabel(log),
                  },
                  ...(record?.logs.some((event) => event.opinion)
                    ? [{ title: '说明', dataIndex: 'opinion', ellipsis: true }]
                    : []),
                ]}
              />
            ),
          },
        ]}
      />
      {target && record && controls.can(instanceAccess.permissions[target.action]) && (
        <ManagementDialog target={target} onClose={() => setTarget(undefined)} />
      )}
    </>
  );
}
