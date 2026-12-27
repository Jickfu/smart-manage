import { Button, Tag } from 'antd';
import { useMemo, useState } from 'react';
import ListTree from '@/domain/common/page/list/ListTree';
import ListTreePanel from '@/domain/common/page/list/ListTreePanel';
import type { ColumnsType } from 'antd/es/table';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { formatOperationTargets } from '@/domain/common/component/formatOperationTargets';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useIndividualDeleteMutation } from '@/domain/common/page/command/useIndividualDeleteMutation';
import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { useWorkbenchStore } from '@/stores/workbench';
import ListPage from '@/domain/common/page/list/ListPage';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { OperationType, type PageComponentProps } from '@/domain/common/page/types';
import { useProcessListAccess } from '../useProcessListAccess';
import { designKeys } from './queryKeys';
import { businessCatalog } from './businessCatalog';
import { designApi } from './api';
import { designAccess } from './permissions';
import type { Definition } from './types';

const editor = 'workflow/process/design/edit';
export default function DesignListPage(props: PageComponentProps) {
  const openAdd = useWorkbenchStore((state) => state.openAddNewTab);
  const openBill = useWorkbenchStore((state) => state.openBillTab);
  const access = useProcessListAccess(designAccess);
  const { can, canList } = access;
  const canDelete = canList && can(designAccess.permissions.delete);
  const confirmOperation = useOperationConfirm();
  const client = useQueryClient();
  const [scope, setScope] = useState('all');
  const businesses = useQuery({
    queryKey: designKeys.businesses,
    queryFn: designApi.businesses,
    enabled: props.active && canList,
    meta: { errorPresentation: 'local-initial' },
  });
  const catalog = useMemo(() => businessCatalog(businesses.data ?? []), [businesses.data]);
  const missingScope =
    businesses.isSuccess && scope !== 'all' && catalog.businessTypes(scope)?.length === 0;
  const businessTypes = catalog.businessTypes(missingScope ? 'all' : scope);
  const list = useListPageQuery({
    enabled: props.active && canList,
    queryKey: designKeys.list({ businessTypes }),
    queryFn: (params) => designApi.listPage({ ...params, businessTypes }),
  });
  if (missingScope) {
    setScope('all');
    list.resetPage();
  }
  const error =
    access.error ?? getBlockingQueryError(list.query) ?? getBlockingQueryError(businesses);
  const selection = useListSelection(list.records, {
    ...list.selectionScope,
    blocked: !canDelete || Boolean(error),
  });
  const remove = useIndividualDeleteMutation(
    (draft: Definition) => designApi.delete({ id: draft.id, version: draft.version }),
    selection.retainFailed,
    designKeys.detail,
    () => client.invalidateQueries({ queryKey: designKeys.lists() }, { throwOnError: true }),
  );
  const drafts = selection.selectedRecords;
  const confirmDelete = () => {
    void confirmOperation({
      type: 'delete',
      title: '删除未发布草稿',
      description: `${formatOperationTargets(drafts.map((draft) => draft.code))}\n删除后无法恢复，是否继续？`,
      confirmText: '删除',
      onConfirm: () => remove.mutateAsync(drafts),
    });
  };
  const columns: ColumnsType<Definition> = [
    {
      ellipsis: true,
      title: '流程编码',
      dataIndex: 'code',
      width: 150,
      render: (code, record) =>
        can(designAccess.permissions.detail) ? (
          <Button
            type="link"
            size="small"
            onClick={() =>
              openBill(
                props.appNumber,
                editor,
                record.id,
                can(designAccess.permissions.save) ? OperationType.EDIT : OperationType.VIEW,
              )
            }
          >
            {code}
          </Button>
        ) : (
          code
        ),
    },
    { ellipsis: true, title: '流程名称', dataIndex: 'name' },
    {
      ellipsis: true,
      title: '业务单据',
      dataIndex: 'businessType',
      width: 125,
      render: (key) => businesses.data?.find((item) => item.key === key)?.name ?? key,
    },
    {
      ellipsis: true,
      title: '最新发布版',
      dataIndex: 'publishedVersion',
      width: 115,
      render: (value) => (value ? <Tag color="blue">V{value}</Tag> : <Tag>未发布</Tag>),
    },
    { ellipsis: true, title: '创建人', dataIndex: 'createUserName', width: 90 },
    { ellipsis: true, title: '创建时间', dataIndex: 'createTime', width: 160 },
    { ellipsis: true, title: '修改人', dataIndex: 'updateUserName', width: 90 },
    { ellipsis: true, title: '修改时间', dataIndex: 'updateTime', width: 160 },
  ];
  return (
    <ListPage<Definition>
      {...props}
      title="流程设计"
      access={designAccess}
      treePanel={
        <ListTreePanel>
          <ListTree
            virtual={false}
            blockNode
            defaultExpandedKeys={['all']}
            selectedKeys={[scope]}
            treeData={catalog.treeData}
            onSelect={(keys) => {
              setScope(String(keys[0] ?? 'all'));
              list.resetPage();
            }}
          />
        </ListTreePanel>
      }
      columnFeatures={{
        code: { label: '流程编码', filter: { type: 'string' }, sorter: true },
        name: { label: '流程名称', filter: { type: 'string' }, sorter: true },
        publishedVersion: { label: '最新发布版', filter: { type: 'number' }, sorter: true },
        createTime: { label: '创建时间', filter: { type: 'date' }, sorter: true },
        updateTime: { label: '修改时间', filter: { type: 'date' }, sorter: true },
      }}
      {...list.columnQueryProps}
      columns={columns}
      dataSource={canList ? list.records : []}
      rowKey="id"
      pageNum={list.pageNum}
      pageSize={list.pageSize}
      total={canList ? list.total : 0}
      onPageChange={list.onPageChange}
      onAddNew={() => openAdd(props.appNumber, editor)}
      onRefresh={() => {
        list.onRefresh();
        if (businesses.isEnabled) void businesses.refetch();
      }}
      onQuickSearch={list.onSearch}
      filterSummary={list.keyword ? '关键字：' + list.keyword : undefined}
      quickSearchPlaceholder="搜索流程编码或名称"
      selectMode={canDelete ? 'checkbox' : undefined}
      isRowSelectable={(row) => row.publishedVersion === 0}
      selectedRowKeys={selection.selectedRowKeys}
      onSelectChange={selection.setSelectedRowKeys}
      toolbarActions={[
        { builtin: 'add' },
        { builtin: 'refresh' },
        {
          key: 'deleteDraft',
          label: '删除草稿',
          permission: designAccess.permissions.delete,
          danger: true,
          disabled:
            !drafts.length ||
            drafts.some((draft) => draft.publishedVersion !== 0) ||
            remove.isPending,
          onClick: confirmDelete,
        },
      ]}
      loading={access.loading || isInitialQueryPending(list.query, businesses)}
      error={error}
      onRetry={() => {
        if (access.error) return void access.refetch();
        list.onRefresh();
        if (businesses.isEnabled) void businesses.refetch();
      }}
    />
  );
}
