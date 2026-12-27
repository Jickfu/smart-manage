import { useEffect, useRef } from 'react';
import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { Button, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { beijingNow, DATE_FORMAT, parseBeijingTime } from '@/domain/common/component/beijingTime';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import ListPage from '@/domain/common/page/list/ListPage';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import type { ListColumnFeatures, ListFilterCondition } from '@/domain/common/page/list/listQuery';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import { useWorkbenchStore } from '@/stores/workbench';
import { inboxAdminApi } from './api';
import { hasUnsavedDraft } from './broadcastDraft';
import { inboxBroadcastAccess } from './permissions';
import { inboxAdminQueryKeys } from './queryKeys';
import type { InboxLevel, InboxMessageListItem, InboxMessageStatus } from './types';

import { inboxLevelLabels, inboxStatusLabels } from './inboxPresentation';
import './InboxMessageListPage.css';
const statusColors: Record<InboxMessageStatus, string> = {
  DRAFT: 'default',
  PENDING: 'processing',
  PUBLISHING: 'processing',
  PUBLISHED: 'success',
  FAILED: 'error',
};
const columnFeatures: ListColumnFeatures = {
  title: { label: '标题', filter: { type: 'string' }, sorter: true },
  level: {
    label: '级别',
    filter: {
      type: 'enum',
      options: Object.entries(inboxLevelLabels).map(([value, label]) => ({ value, label })),
    },
    sorter: true,
  },
  status: {
    label: '状态',
    filter: {
      type: 'enum',
      options: Object.entries(inboxStatusLabels).map(([value, label]) => ({ value, label })),
    },
    sorter: true,
  },
  drafterName: { label: '拟稿人', filter: { type: 'string' }, sorter: true },
  senderName: { label: '发布人', filter: { type: 'string' }, sorter: true },
  recipientCount: { label: '收件人数', filter: { type: 'number' }, sorter: true },
  publishTime: { label: '发布时间', filter: { type: 'date' }, sorter: true },
  expireTime: { label: '失效时间', filter: { type: 'date' }, sorter: true },
  createTime: { label: '创建时间', filter: { type: 'date' }, sorter: true },
};

function initialBroadcastFilters(context: PageComponentProps['context']) {
  const filters: ListFilterCondition[] = [];
  const statuses = context?.status
    ?.split(',')
    .filter((value) => Object.hasOwn(inboxStatusLabels, value));
  if (statuses?.length)
    filters.push({ field: 'status', type: 'enum', operator: 'IN', values: statuses });
  if (context?.publishDate && parseBeijingTime(context.publishDate, DATE_FORMAT).isValid()) {
    filters.push({
      field: 'publishTime',
      type: 'date',
      operator: 'EQ',
      value: context.publishDate,
    });
  }
  return filters;
}

function expired(record: InboxMessageListItem) {
  return !parseBeijingTime(record.expireTime).isAfter(beijingNow());
}

export default function InboxMessageListPage(props: PageComponentProps) {
  // 仅显式定位重置单例页签中的页码、搜索和选择。普通切换保留原条件。
  return <InboxMessageListContent key={props.context?.revision} {...props} />;
}

function InboxMessageListContent(props: PageComponentProps) {
  const isAdministrator = useUserStore(selectIsAdministrator);
  const { can } = usePermissionAccess(inboxBroadcastAccess.prefix);
  const canView = can(inboxBroadcastAccess.permissions.detail);
  const canSave = can(inboxBroadcastAccess.permissions.save);
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const openAddNewTab = useWorkbenchStore((state) => state.openAddNewTab);
  const confirmOperation = useOperationConfirm();
  const feedback = useOperationFeedback();
  const queryClient = useQueryClient();
  const list = useListPageQuery({
    queryKey: inboxAdminQueryKeys.list({}),
    queryFn: inboxAdminApi.listPage,
    initialColumnFilters: () => initialBroadcastFilters(props.context),
  });
  const {
    selectedRowKeys: selectedKeys,
    setSelectedRowKeys: setSelectedKeys,
    singleSelectedRecord: selected,
  } = useListSelection(list.records, list.selectionScope);
  const previewRevision = useRef(0);
  useEffect(
    () => () => {
      // 切换选择、离开列表或撤销权限后，迟到的预览不能在其他页面弹出全站发布确认。
      previewRevision.current += 1;
    },
    [selected?.id, props.active, canView, isAdministrator],
  );
  const preview = useQuery({
    queryKey: inboxAdminQueryKeys.detail(selected?.id),
    queryFn: () => inboxAdminApi.detail(selected!.id),
    enabled: false,
  });
  const command = useCommandMutation({
    mutationFn: async (record: Pick<InboxMessageListItem, 'id' | 'version' | 'status'>) => {
      if (record.status === 'FAILED') {
        await inboxAdminApi.retry({ id: record.id, version: record.version });
        return '已提交重试';
      }
      await inboxAdminApi.publish({ id: record.id, version: record.version });
      return '已进入发布队列';
    },
    onSuccess: async (message, record) => {
      setSelectedKeys([]);
      await Promise.all([
        queryClient.invalidateQueries(
          { queryKey: inboxAdminQueryKeys.lists() },
          { throwOnError: true },
        ),
        queryClient.invalidateQueries(
          { queryKey: inboxAdminQueryKeys.detail(record.id) },
          { throwOnError: true },
        ),
      ]);
      feedback.success(message);
    },
  });
  const columns: ColumnsType<InboxMessageListItem> = [
    {
      title: '标题',
      dataIndex: 'title',
      ellipsis: true,
      render: (value: string, record) =>
        canView ? (
          <Button
            type="link"
            size="small"
            onClick={() =>
              openBillTab(
                props.appNumber,
                componentKeys.inboxBroadcastEdit,
                record.id,
                record.status === 'DRAFT' && canSave ? OperationType.EDIT : OperationType.VIEW,
              )
            }
          >
            {value}
          </Button>
        ) : (
          value
        ),
    },
    {
      ellipsis: true,
      title: '级别',
      dataIndex: 'level',
      width: 90,
      render: (value: InboxLevel) => inboxLevelLabels[value],
    },
    {
      ellipsis: true,
      title: '状态',
      dataIndex: 'status',
      width: 110,
      render: (value: InboxMessageStatus) => (
        <Tag color={statusColors[value]}>{inboxStatusLabels[value]}</Tag>
      ),
    },
    {
      ellipsis: true,
      title: '拟稿人',
      dataIndex: 'drafterName',
      width: 120,
      render: (value) => value ?? '—',
    },
    {
      ellipsis: true,
      title: '发布人',
      dataIndex: 'senderName',
      width: 120,
      render: (value) => value ?? '—',
    },
    { ellipsis: true, title: '收件人数', dataIndex: 'recipientCount', width: 110 },
    {
      ellipsis: true,
      title: '发布时间',
      dataIndex: 'publishTime',
      width: 170,
      render: (value) => value ?? '—',
    },
    { ellipsis: true, title: '失效时间', dataIndex: 'expireTime', width: 170 },
  ];
  const canPublish = selected?.status === 'DRAFT' || selected?.status === 'FAILED';
  const isExpired = canPublish && expired(selected);
  const confirmPublish = async () => {
    if (!selected || !canPublish || !canView || !isAdministrator) return;
    if (hasUnsavedDraft(selected.id)) {
      feedback.warning('该消息还有未保存的修改，请先保存草稿或放弃修改后再发布');
      return;
    }
    // 预览与发布共用服务端同一版本。刷新期间选择变化或外部已修改时，不能用旧标题确认新内容。
    const revision = previewRevision.current;
    const result = await preview.refetch({ cancelRefetch: false });
    const record = result.data;
    if (
      revision !== previewRevision.current ||
      !result.isSuccess ||
      !record ||
      record.id !== selected.id
    )
      return;
    if (
      record.version !== selected.version ||
      record.status !== selected.status ||
      expired(record)
    ) {
      feedback.warning('消息已过期或内容发生变化，请刷新后核对');
      list.onRefresh();
      return;
    }
    const retry = record.status === 'FAILED';
    await confirmOperation({
      type: 'warning',
      title: retry ? '确认重试发布？' : '确认发布全站消息？',
      description: (
        <>
          <div className="sm-inbox-broadcast-preview">
            <strong>{record.title}</strong>
            <div>{record.content}</div>
          </div>
          <div>失效时间 {record.expireTime}</div>
          <div>将发送给发布时所有启用用户，发布后不能修改。</div>
        </>
      ),
      confirmText: retry ? '重试发布' : '确认发布',
      onConfirm: () =>
        command.mutateAsync({ id: record.id, version: record.version, status: record.status }),
    });
  };
  return (
    <ListPage<InboxMessageListItem>
      {...props}
      title="消息发布"
      access={inboxBroadcastAccess}
      loading={list.query.isLoading}
      error={getBlockingQueryError(list.query) as Error | null}
      onRetry={() => list.query.refetch()}
      total={list.total}
      pageNum={list.pageNum}
      pageSize={list.pageSize}
      quickSearchPlaceholder="搜索消息标题/正文"
      onAddNew={() => openAddNewTab(props.appNumber, componentKeys.inboxBroadcastEdit)}
      toolbarActions={[
        { builtin: 'add' },
        { builtin: 'refresh' },
        ...(isAdministrator && canView
          ? [
              {
                key: 'publish',
                label: selected?.status === 'FAILED' ? '重试发布' : '发布',
                permission:
                  selected?.status === 'FAILED'
                    ? inboxBroadcastAccess.permissions.retry
                    : inboxBroadcastAccess.permissions.publish,
                disabled: !canPublish || isExpired,
                loading: command.isPending || preview.isFetching,
                onClick: () => void confirmPublish(),
              },
            ]
          : []),
      ]}
      toolbarExtra={
        isAdministrator && isExpired ? (
          <span role="status">
            {selected.status === 'FAILED'
              ? '消息已过期，无法重试发布'
              : '请先调整已过期的草稿失效时间'}
          </span>
        ) : undefined
      }
      onRefresh={list.onRefresh}
      onQuickSearch={list.onSearch}
      onPageChange={list.onPageChange}
      rowKey="id"
      columns={columns}
      expandedFilterFields={['level', 'status', 'publishTime']}
      columnFeatures={columnFeatures}
      {...list.columnQueryProps}
      dataSource={list.records}
      selectMode="checkbox"
      selectedRowKeys={selectedKeys}
      onSelectChange={setSelectedKeys}
    />
  );
}
