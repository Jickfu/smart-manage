import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useMemo, useState } from 'react';
import { Button, Tag } from 'antd';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import type { DataNode } from 'antd/es/tree';
import type { ColumnsType } from 'antd/es/table';
import { useQueryClient } from '@tanstack/react-query';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import ListPage from '@/domain/common/page/list/ListPage';
import ListTreePanel from '@/domain/common/page/list/ListTreePanel';
import ListTree from '@/domain/common/page/list/ListTree';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { useWorkbenchStore } from '@/stores/workbench';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { directoryTree, useParameterDirectory } from './parameterDirectory';
import { sysParamApi } from './api';
import { sysParamAccess } from './permissions';
import { sysParamQueryKeys } from './queryKeys';
import type { SysParamVO } from './types';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';

const columnFeatures: ListColumnFeatures = {
  number: { label: '编码', filter: { type: 'string' }, sorter: true },
  name: { label: '名称', filter: { type: 'string' }, sorter: true },
  appName: { label: '所属应用', filter: { type: 'string' } },
  featureName: { label: '所属功能', filter: { type: 'string' } },
  value: { label: '参数值', filter: { type: 'string' } },
  description: { label: '描述', filter: { type: 'string' } },
  isSystem: {
    label: '类型',
    filter: {
      type: 'boolean',
      options: [
        { label: '系统内置', value: true },
        { label: '自定义', value: false },
      ],
    },
  },
};

const EDIT_KEY = componentKeys.sysParamEdit;

type Scope =
  | { type: 'all' }
  | { type: 'global' }
  | { type: 'domain'; id: string }
  | { type: 'app'; id: string }
  | { type: 'feature'; id: string };

const SysParamListPage = (props: PageComponentProps) => {
  const feedback = useOperationFeedback();
  const confirmOperation = useOperationConfirm();
  const [scope, setScope] = useState<Scope>({ type: 'all' });
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const openAddNewTab = useWorkbenchStore((state) => state.openAddNewTab);
  const queryClient = useQueryClient();
  const { can } = usePermissionAccess(sysParamAccess.prefix);
  const treeQuery = useParameterDirectory();
  // 功能可见性和目录归属会在其他页面更新。树刷新成功后，不能继续用已经消失的节点筛选。
  const missingScope =
    treeQuery.isSuccess &&
    scope.type !== 'all' &&
    scope.type !== 'global' &&
    !treeQuery.data.some((row) => {
      if (scope.type === 'feature') return row.id === scope.id;
      return (scope.type === 'domain' ? row.domainId : row.appId) === scope.id;
    });
  const scopeParams = {
    featureId: !missingScope && scope.type === 'feature' ? scope.id : undefined,
    appId: !missingScope && scope.type === 'app' ? scope.id : undefined,
    domainId: !missingScope && scope.type === 'domain' ? scope.id : undefined,
    globalOnly: scope.type === 'global' ? true : undefined,
  };
  const {
    records,
    total,
    pageNum,
    pageSize,
    keyword,
    query,
    onSearch,
    onPageChange,
    onRefresh,
    resetPage,
    selectionScope,
    columnQueryProps,
  } = useListPageQuery({
    queryKey: sysParamQueryKeys.list(scopeParams),
    queryFn: (params) => sysParamApi.listPage({ ...params, ...scopeParams }),
  });
  if (missingScope) {
    setScope({ type: 'all' });
    resetPage();
  }
  const { selectedRowKeys, setSelectedRowKeys, selectedRecords, clearSelection } = useListSelection(
    records,
    selectionScope,
  );
  const deleteMutation = useCommandMutation({
    mutationFn: sysParamApi.delete,
    onSuccess: async () => {
      clearSelection();
      await queryClient.invalidateQueries({ queryKey: sysParamQueryKeys.all });
      feedback.success('删除成功');
    },
  });
  const treeData = useMemo<DataNode[]>(() => {
    return [
      {
        key: 'all',
        title: '全部参数',
        children: directoryTree(treeQuery.data ?? [], true),
      },
      { key: 'global', title: '全局参数', isLeaf: true },
    ];
  }, [treeQuery.data]);
  const columns: ColumnsType<SysParamVO> = [
    {
      ellipsis: true,
      title: '编码',
      dataIndex: 'number',
      width: 180,
      render: (text, record) =>
        can(sysParamAccess.permissions.detail) ? (
          <Button
            type="link"
            size="small"
            onClick={() => openBillTab(props.appNumber, EDIT_KEY, record.id, OperationType.EDIT)}
          >
            {text}
          </Button>
        ) : (
          text
        ),
    },
    { ellipsis: true, title: '名称', dataIndex: 'name', width: 180 },
    {
      ellipsis: true,
      title: '所属应用',
      dataIndex: 'appName',
      width: 160,
      render: (value) => value ?? '全局参数',
    },
    {
      ellipsis: true,
      title: '所属功能',
      dataIndex: 'featureName',
      width: 160,
      render: (value) => value ?? '—',
    },
    { title: '参数值', dataIndex: 'value', ellipsis: true },
    { title: '描述', dataIndex: 'description', ellipsis: true },
    {
      ellipsis: true,
      title: '类型',
      dataIndex: 'isSystem',
      width: 100,
      render: (value) => (value ? <Tag color="blue">系统内置</Tag> : <Tag>自定义</Tag>),
    },
  ];
  return (
    <ListPage<SysParamVO>
      {...props}
      title="系统参数"
      access={sysParamAccess}
      loading={query.isLoading || treeQuery.isLoading}
      error={(getBlockingQueryError(query) ?? getBlockingQueryError(treeQuery)) as Error | null}
      onRetry={() => Promise.all([query.refetch(), treeQuery.refetch()])}
      total={total}
      pageNum={pageNum}
      pageSize={pageSize}
      treePanel={
        <ListTreePanel>
          <ListTree
            virtual={false}
            treeData={treeData}
            blockNode
            defaultExpandedKeys={['all']}
            selectedKeys={[
              scope.type === 'all' || scope.type === 'global'
                ? scope.type
                : `${scope.type}:${scope.id}`,
            ]}
            onSelect={(keys) => {
              const key = String(keys[0] ?? 'all');
              clearSelection();
              resetPage();
              if (key === 'global') setScope({ type: 'global' });
              else if (key.startsWith('domain:'))
                setScope({ type: 'domain', id: key.slice('domain:'.length) });
              else if (key.startsWith('app:'))
                setScope({ type: 'app', id: key.slice('app:'.length) });
              else if (key.startsWith('feature:'))
                setScope({ type: 'feature', id: key.slice('feature:'.length) });
              else setScope({ type: 'all' });
            }}
          />
        </ListTreePanel>
      }
      quickSearchPlaceholder="搜索编码/名称"
      filterSummary={keyword ? `关键字：${keyword}` : undefined}
      onAddNew={() => openAddNewTab(props.appNumber, EDIT_KEY)}
      toolbarActions={[
        { builtin: 'add' },
        { builtin: 'refresh' },
        {
          key: 'delete',
          label: '删除',
          permission: sysParamAccess.permissions.delete,
          danger: true,
          disabled: selectedRowKeys.length !== 1 || selectedRecords[0]?.isSystem,
          loading: deleteMutation.isPending,
          onClick: () => {
            const record = selectedRecords[0];
            if (!record) return;
            void confirmOperation({
              type: 'delete',
              title: '确认删除系统参数？',
              description: record.number,
              confirmText: '删除',
              onConfirm: () => deleteMutation.mutateAsync(record.id),
            });
          },
        },
      ]}
      onRefresh={() => {
        clearSelection();
        onRefresh();
        void treeQuery.refetch();
      }}
      onQuickSearch={onSearch}
      onPageChange={onPageChange}
      rowKey="id"
      columns={columns}
      expandedFilterFields={['isSystem']}
      columnFeatures={columnFeatures}
      {...columnQueryProps}
      dataSource={records}
      selectMode="checkbox"
      selectedRowKeys={selectedRowKeys}
      onSelectChange={setSelectedRowKeys}
    />
  );
};

export default SysParamListPage;
