import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { Button, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useQueryClient } from '@tanstack/react-query';
import ListPage from '@/domain/common/page/list/ListPage';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { emailRecordQueryKeys } from './queryKeys';
import { emailApi } from './api';
import { recordAccess } from './permissions';
import { emailStatusLabels, type EmailRecord } from './types';
import { useEmailReceipt } from './useEmailReceipt';
import type { ListFilterCondition, ListColumnFeatures } from '@/domain/common/page/list/listQuery';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
const columnFeatures: ListColumnFeatures = {
  id: { label: '任务 ID', filter: { type: 'number' } },
  sourceTaskId: { label: '来源任务 ID', filter: { type: 'number' } },
  sceneKey: { label: '业务场景', filter: { type: 'string' } },
  completedTime: { label: '完成时间', filter: { type: 'date' }, sorter: true },
  subject: { label: '主题', filter: { type: 'string' }, sorter: true },
  toAddresses: { label: '收件人', filter: { type: 'string' } },
  accountNumber: { label: '发信账号', filter: { type: 'string' } },
  status: {
    label: '状态',
    filter: {
      type: 'enum',
      options: Object.entries(emailStatusLabels).map(([value, label]) => ({ value, label })),
    },
    sorter: true,
  },
  attemptCount: { label: '尝试次数', filter: { type: 'number' } },
  createTime: { label: '创建时间', filter: { type: 'date' }, sorter: true },
};
function recordFilters(context?: Record<string, string>): ListFilterCondition[] {
  const filters: ListFilterCondition[] = [];
  for (const field of ['id', 'sourceTaskId']) {
    const value = context?.[field];
    if (value && /^\d{1,19}$/.test(value))
      filters.push({ field, type: 'number', operator: 'EQ', value });
  }
  if (context?.status && Object.hasOwn(emailStatusLabels, context.status)) {
    filters.push({ field: 'status', type: 'enum', operator: 'IN', values: [context.status] });
  }
  if (context?.begin && context.end) {
    filters.push(
      context.begin === context.end
        ? { field: 'completedTime', type: 'date', operator: 'EQ', value: context.begin }
        : {
            field: 'completedTime',
            type: 'date',
            operator: 'BETWEEN',
            values: [context.begin, context.end],
          },
    );
  }
  return filters;
}

const EmailRecordPage = (props: PageComponentProps) => (
  <RecordList key={props.context?.revision} {...props} />
);
const RecordList = (props: PageComponentProps) => {
  const receipt = useEmailReceipt('retry');
  const feedback = useOperationFeedback();
  const confirmOperation = useOperationConfirm();
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const queryClient = useQueryClient();
  const list = useListPageQuery({
    queryKey: emailRecordQueryKeys.list({}),
    queryFn: emailApi.recordList,
    initialColumnFilters: () => recordFilters(props.context),
  });
  const {
    selectedRowKeys: selectedKeys,
    setSelectedRowKeys: setSelectedKeys,
    singleSelectedRecord: selected,
  } = useListSelection(list.records, list.selectionScope);
  const command = useCommandMutation({
    mutationFn: (record: EmailRecord) =>
      emailApi.cancel({ id: record.id, version: record.version }),
    onSuccess: async (_, record) => {
      setSelectedKeys([]);
      await Promise.all(
        [emailRecordQueryKeys.lists(), emailRecordQueryKeys.detail(record.id)].map((queryKey) =>
          queryClient.invalidateQueries({ queryKey }, { throwOnError: true }),
        ),
      );
      feedback.success('已取消');
    },
  });
  const columns: ColumnsType<EmailRecord> = [
    {
      ellipsis: true,
      title: '主题',
      dataIndex: 'subject',
      width: 260,
      render: (value: string, record) => (
        <Button
          type="link"
          size="small"
          onClick={() =>
            openBillTab(
              props.appNumber,
              'sys/message/email-record/detail',
              record.id,
              OperationType.VIEW,
            )
          }
        >
          {value}
        </Button>
      ),
    },
    {
      title: '收件人',
      key: 'toAddresses',
      dataIndex: 'to',
      width: 260,
      ellipsis: true,
      render: (value: string[]) => value.join('; '),
    },
    { ellipsis: true, title: '发信账号', dataIndex: 'accountNumber', width: 140 },
    {
      ellipsis: true,
      title: '状态',
      dataIndex: 'status',
      width: 120,
      render: (value: string) => (
        <Tag
          color={
            value === 'SUCCESS'
              ? 'success'
              : value === 'FAILED' || value === 'UNKNOWN'
                ? 'error'
                : 'default'
          }
        >
          {emailStatusLabels[value] ?? value}
        </Tag>
      ),
    },
    { ellipsis: true, title: '尝试', dataIndex: 'attemptCount', width: 80 },
    { ellipsis: true, title: '业务场景', dataIndex: 'sceneKey', width: 165 },
    { ellipsis: true, title: '创建时间', dataIndex: 'createTime', width: 180 },
    { ellipsis: true, title: '完成时间', dataIndex: 'completedTime', width: 180 },
    { ellipsis: true, title: '任务 ID', dataIndex: 'id', width: 185 },
    { ellipsis: true, title: '来源任务 ID', dataIndex: 'sourceTaskId', width: 185 },
  ];
  return (
    <ListPage<EmailRecord>
      {...props}
      title="发送记录"
      notice={receipt.notice}
      access={recordAccess}
      loading={list.query.isLoading}
      error={getBlockingQueryError(list.query) as Error | null}
      onRetry={() => list.query.refetch()}
      total={list.total}
      pageNum={list.pageNum}
      pageSize={list.pageSize}
      quickSearchPlaceholder="搜索主题或收件地址"
      toolbarActions={[
        { builtin: 'refresh' },
        {
          key: 'retry',
          label: '重新发送',
          permission: recordAccess.permissions.retry,
          disabled:
            !!receipt.pending ||
            !selected ||
            selected.sensitiveContent ||
            !['FAILED', 'UNKNOWN', 'CANCELLED'].includes(selected.status),
          loading: receipt.isPending,
          onClick: () =>
            selected &&
            void confirmOperation({
              type: 'normal',
              title: '确认创建新的重发任务？',
              description:
                selected.status === 'UNKNOWN'
                  ? '原邮件可能已被 SMTP 服务器接收，重发可能导致重复收件。请核实后再继续。'
                  : `原邮件记录 ID：${selected.id}。\n系统将根据原邮件内容创建一条新的发送任务，是否继续？`,
              confirmText: '重新发送',
              onConfirm: async () => {
                if (await receipt.submit(selected.id)) setSelectedKeys([]);
              },
            }),
        },
        {
          key: 'cancel',
          label: '取消',
          permission: recordAccess.permissions.cancel,
          disabled: !selected || !['PENDING', 'RETRY_WAIT'].includes(selected.status),
          loading: command.isPending,
          onClick: () => selected && command.mutate(selected),
        },
      ]}
      onRefresh={list.onRefresh}
      onQuickSearch={list.onSearch}
      onPageChange={list.onPageChange}
      rowKey="id"
      columns={columns}
      expandedFilterFields={[
        'status',
        'createTime',
        'completedTime',
        'id',
        'sourceTaskId',
        'sceneKey',
      ]}
      columnFeatures={columnFeatures}
      {...list.columnQueryProps}
      dataSource={list.records}
      selectMode="checkbox"
      selectedRowKeys={selectedKeys}
      onSelectChange={setSelectedKeys}
    />
  );
};
export default EmailRecordPage;
