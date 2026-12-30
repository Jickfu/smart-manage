import { Button, Tag } from 'antd';
import { useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import type { ColumnsType } from 'antd/es/table';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import { useProcessListAccess } from '../useProcessListAccess';
import { useWorkbenchStore } from '@/stores/workbench';
import ListFilterSummary from '@/domain/common/page/list/ListFilterSummary';
import ListPage from '@/domain/common/page/list/ListPage';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { OperationType, type PageComponentProps } from '@/domain/common/page/types';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { managementKeys } from './queryKeys';
import { managementApi } from './api';
import { BindingHistory } from './BindingHistory';
import { MatchSimulation } from './MatchSimulation';
import { managementAccess } from './permissions';
import type { Binding } from './types';
import {
  availableDetails,
  availableFields,
  parseCondition,
  previewCondition,
} from '../design/model';
import { designApi } from '../design/api';
import { designAccess } from '../design/permissions';
import { designKeys } from '../design/queryKeys';

const editor = 'workflow/process/management/edit';
export default function ManagementListPage(props: PageComponentProps) {
  return <ManagementList key={props.context?.revision} {...props} />;
}

function ManagementList(props: PageComponentProps) {
  const [definitionId, setDefinitionId] = useState(props.context?.definitionId);
  const [simulating, setSimulating] = useState(false);
  const [history, setHistory] = useState<Binding>();
  const openAdd = useWorkbenchStore((state) => state.openAddNewTab);
  const openBill = useWorkbenchStore((state) => state.openBillTab);
  const access = useProcessListAccess(managementAccess);
  const { can, canList } = access;
  const administrator = useUserStore(selectIsAdministrator);
  const canView = canList && can(managementAccess.permissions.detail);
  const design = usePermissionAccess(designAccess.prefix);
  const canChooseVersion =
    design.can(designAccess.permissions.list) && design.can(designAccess.permissions.detail);
  const businesses = useQuery({
    queryKey: designKeys.businesses,
    queryFn: designApi.businesses,
    enabled: props.active && canView,
    meta: { errorPresentation: 'local-initial' },
  });
  const list = useListPageQuery({
    enabled: props.active && canList,
    queryKey: managementKeys.list({ definitionId }),
    queryFn: (params) => managementApi.listPage({ ...params, definitionId }),
  });
  const error =
    access.error ??
    getBlockingQueryError(list.query) ??
    (businesses.isEnabled ? getBlockingQueryError(businesses) : null);
  if (!canView || error) {
    if (history) setHistory(undefined);
    if (simulating) setSimulating(false);
  }
  const {
    selectedRowKeys,
    singleSelectedRecord: record,
    setSelectedRowKeys,
    clearSelection,
  } = useListSelection(list.records, {
    ...list.selectionScope,
    blocked: !canList || Boolean(error),
  });
  const queryClient = useQueryClient();
  const confirm = useOperationConfirm();
  const mutation = useCommandMutation({
    mutationFn: managementApi.enable,
    successMessage: (form) => (form.enabled ? '启用成功' : '停用成功'),
    onSuccess: () => {
      clearSelection();
      return queryClient.invalidateQueries(
        { queryKey: managementKeys.all },
        { throwOnError: true },
      );
    },
  });
  const columns: ColumnsType<Binding> = [
    {
      ellipsis: true,
      title: '方案名称',
      dataIndex: 'name',
      width: 155,
      render: (name, item) =>
        can(managementAccess.permissions.detail) ? (
          <Button
            type="link"
            size="small"
            onClick={() =>
              openBill(
                props.appNumber,
                editor,
                item.id,
                can(managementAccess.permissions.save) ? OperationType.EDIT : OperationType.VIEW,
              )
            }
          >
            {name}
          </Button>
        ) : (
          name
        ),
    },
    {
      ellipsis: true,
      title: '流程版本',
      dataIndex: 'definitionName',
      width: 130,
      render: (name, item) => name + ' V' + item.publishedVersion,
    },
    {
      ellipsis: true,
      title: '适用组织',
      dataIndex: 'orgName',
      width: 140,
      render: (name, item) =>
        item.orgId ? (name ?? item.orgId) + (item.includeChildren ? '（含下级）' : '') : '全部组织',
    },
    {
      ellipsis: true,
      title: '启动条件',
      dataIndex: 'condition',
      render: (value, record) => {
        if (!value) return '无附加限制';
        const business = businesses.isEnabled
          ? businesses.data?.find((item) => item.key === record.businessType)
          : undefined;
        const summary = previewCondition(
          parseCondition(value),
          availableFields(business),
          availableDetails(business),
        );
        return <span title={summary}>{summary}</span>;
      },
    },
    { ellipsis: true, title: '优先级', dataIndex: 'priority', width: 90 },
    {
      ellipsis: true,
      title: '状态',
      dataIndex: 'enabled',
      width: 90,
      render: (value) => (value ? <Tag color="green">已启用</Tag> : <Tag>已停用</Tag>),
    },
    { ellipsis: true, title: '创建人', dataIndex: 'createUserName', width: 90 },
    { ellipsis: true, title: '创建时间', dataIndex: 'createTime', width: 160 },
    { ellipsis: true, title: '修改人', dataIndex: 'updateUserName', width: 90 },
    { ellipsis: true, title: '修改时间', dataIndex: 'updateTime', width: 160 },
  ];
  // 普通版本不需要自动执行授权。受限版本收回授权后，管理员仍可停用已有方案。
  function canToggle(enabled: boolean) {
    return Boolean(
      record &&
      record.enabled !== enabled &&
      !mutation.isPending &&
      can(managementAccess.permissions.enable) &&
      (administrator || typeof record.automationAuthorized !== 'boolean') &&
      (!enabled || record.automationAuthorized !== false),
    );
  }
  function toggle(enabled: boolean) {
    if (!record || !canToggle(enabled)) return;
    void confirm({
      type: 'warning',
      title: enabled ? '启用流程方案？' : '停用流程方案？',
      description: record.name + '。变更影响新提交的单据，已发起实例继续使用原方案。',
      confirmText: enabled ? '启用' : '停用',
      onConfirm: () => mutation.mutateAsync({ id: record.id, version: record.version, enabled }),
    });
  }
  return (
    <>
      <ListPage<Binding>
        {...props}
        title="流程管理"
        access={managementAccess}
        columns={columns}
        dataSource={canList ? list.records : []}
        rowKey="id"
        pageNum={list.pageNum}
        pageSize={list.pageSize}
        total={canList ? list.total : 0}
        onPageChange={list.onPageChange}
        onAddNew={canChooseVersion ? () => openAdd(props.appNumber, editor) : undefined}
        onRefresh={() => {
          list.onRefresh();
          if (businesses.isEnabled) void businesses.refetch();
        }}
        onQuickSearch={list.onSearch}
        quickSearchKeyword={list.keyword}
        filterSummary={
          <ListFilterSummary
            items={[
              ...(definitionId
                ? [
                    {
                      key: 'definition',
                      label: '适用流程：' + (props.context?.definitionName ?? definitionId),
                      onRemove: () => {
                        setDefinitionId(undefined);
                        list.resetPage();
                      },
                    },
                  ]
                : []),
              ...(list.keyword
                ? [
                    {
                      key: 'keyword',
                      label: '关键词：' + list.keyword,
                      onRemove: () => list.onSearch(''),
                    },
                  ]
                : []),
            ]}
          />
        }
        quickSearchPlaceholder="搜索方案或流程名称"
        columnFeatures={{
          name: { label: '方案名称', filter: { type: 'string' }, sorter: true },
          priority: { label: '优先级', filter: { type: 'number' }, sorter: true },
          orgName: { label: '适用组织', filter: { type: 'string' }, sorter: true },
          createTime: { label: '创建时间', filter: { type: 'date' }, sorter: true },
          updateTime: { label: '修改时间', filter: { type: 'date' }, sorter: true },
          enabled: {
            label: '状态',
            filter: {
              type: 'boolean',
              options: [
                { label: '已启用', value: true },
                { label: '已停用', value: false },
              ],
            },
            sorter: true,
          },
        }}
        expandedFilterFields={['enabled', 'orgName']}
        {...list.columnQueryProps}
        selectMode="checkbox"
        selectedRowKeys={selectedRowKeys}
        onSelectChange={setSelectedRowKeys}
        toolbarActions={[
          { builtin: 'add' },
          ...([true, false] as const).map((enabled) => ({
            key: enabled ? 'activate' : 'deactivate',
            label: enabled ? '启用' : '停用',
            permission: managementAccess.permissions.enable,
            disabled: !canToggle(enabled),
            onClick: () => toggle(enabled),
          })),
          {
            key: 'simulate',
            label: '模拟匹配',
            permission: managementAccess.permissions.detail,
            onClick: () => setSimulating(true),
          },
          {
            key: 'history',
            label: '变更历史',
            permission: managementAccess.permissions.detail,
            disabled: !record,
            onClick: () => setHistory(record),
          },
          { builtin: 'refresh' },
        ]}
        loading={access.loading || isInitialQueryPending(list.query, businesses)}
        error={error}
        onRetry={() => {
          if (access.error) return void access.refetch();
          list.onRefresh();
          if (businesses.isEnabled) void businesses.refetch();
        }}
      />
      {simulating && !error && canView && (
        <MatchSimulation selected={record} onClose={() => setSimulating(false)} />
      )}
      {history && !error && canView && (
        <BindingHistory
          selected={history}
          businesses={businesses.data ?? []}
          onClose={() => setHistory(undefined)}
        />
      )}
    </>
  );
}
