import { Button, Tag } from 'antd';
import { useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import type { ColumnsType } from 'antd/es/table';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useWorkbenchStore } from '@/stores/workbench';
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
  const [simulating, setSimulating] = useState(false);
  const [history, setHistory] = useState<Binding>();
  const openAdd = useWorkbenchStore((state) => state.openAddNewTab);
  const openBill = useWorkbenchStore((state) => state.openBillTab);
  const { can } = usePermissionAccess(managementAccess.prefix);
  const design = usePermissionAccess(designAccess.prefix);
  const canChooseVersion =
    design.can(designAccess.permissions.list) && design.can(designAccess.permissions.detail);
  const businesses = useQuery({
    queryKey: designKeys.businesses,
    queryFn: designApi.businesses,
    enabled: can(managementAccess.permissions.detail),
    meta: { errorPresentation: 'local-initial' },
  });
  const list = useListPageQuery({
    queryKey: managementKeys.list(),
    queryFn: managementApi.listPage,
  });
  const error =
    getBlockingQueryError(list.query) ??
    (businesses.isEnabled ? getBlockingQueryError(businesses) : null);
  const {
    selectedRowKeys,
    singleSelectedRecord: record,
    setSelectedRowKeys,
    clearSelection,
  } = useListSelection(list.records, { ...list.selectionScope, blocked: Boolean(error) });
  const queryClient = useQueryClient();
  const confirm = useOperationConfirm();
  const mutation = useCommandMutation({
    mutationFn: managementApi.enable,
    successMessage: (form) => (form.enabled ? '启用成功' : '停用成功'),
    onSuccess: () => {
      clearSelection();
      return queryClient.invalidateQueries({ queryKey: managementKeys.all });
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
  function toggle(enabled: boolean) {
    if (!record || record.enabled === enabled) return;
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
        dataSource={list.records}
        rowKey="id"
        pageNum={list.pageNum}
        pageSize={list.pageSize}
        total={list.total}
        onPageChange={list.onPageChange}
        onAddNew={canChooseVersion ? () => openAdd(props.appNumber, editor) : undefined}
        onRefresh={() => {
          list.onRefresh();
          if (businesses.isEnabled) void businesses.refetch();
        }}
        onQuickSearch={list.onSearch}
        filterSummary={list.keyword ? '关键字：' + list.keyword : undefined}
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
            disabled: !record || record.enabled === enabled || mutation.isPending,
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
        loading={list.query.isLoading || businesses.isLoading}
        error={error}
        onRetry={() =>
          Promise.all([list.query.refetch(), businesses.isEnabled && businesses.refetch()])
        }
      />
      {simulating && !error && can(managementAccess.permissions.detail) && (
        <MatchSimulation selected={record} onClose={() => setSimulating(false)} />
      )}
      {history && !error && can(managementAccess.permissions.detail) && (
        <BindingHistory
          selected={history}
          businesses={businesses.data ?? []}
          onClose={() => setHistory(undefined)}
        />
      )}
    </>
  );
}
