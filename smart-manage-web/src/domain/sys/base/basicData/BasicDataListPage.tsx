import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useMemo, useState } from 'react';
import { Button, Input, Tag } from 'antd';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import DeleteOutlined from '@ant-design/icons/DeleteOutlined';
import EditOutlined from '@ant-design/icons/EditOutlined';
import PlusOutlined from '@ant-design/icons/PlusOutlined';
import type { DataNode } from 'antd/es/tree';
import type { ColumnsType } from 'antd/es/table';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import ListPage from '@/domain/common/page/list/ListPage';
import ListTreePanel from '@/domain/common/page/list/ListTreePanel';
import ListTree from '@/domain/common/page/list/ListTree';
import { PermissionActions } from '@/domain/common/page/access/PermissionActions';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { useEnabledMutation } from '@/domain/common/page/command/useEnabledMutation';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { basicDataApi } from './api';
import BasicDataCategoryEditModal from './BasicDataCategoryEditModal';
import { basicDataAccess } from './permissions';
import { basicDataQueryKeys } from './queryKeys';
import type { BasicDataListVO, BasicDataTreeNode } from './types';
import './BasicDataListPage.css';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';

const columnFeatures: ListColumnFeatures = {
  number: { label: '编码', filter: { type: 'string' } },
  name: { label: '名称', filter: { type: 'string' } },
  namePath: { label: '长名称', filter: { type: 'string' } },
  numberPath: { label: '长编码', filter: { type: 'string' } },
  level: { label: '级次', filter: { type: 'number' } },
  isLeaf: {
    label: '叶子节点',
    filter: {
      type: 'boolean',
      options: [
        { label: '叶子节点', value: true },
        { label: '非叶子节点', value: false },
      ],
    },
  },
  enabled: {
    label: '状态',
    filter: {
      type: 'boolean',
      options: [
        { label: '启用', value: true },
        { label: '停用', value: false },
      ],
    },
  },
  systemPreset: {
    label: '系统预置',
    filter: {
      type: 'boolean',
      options: [
        { label: '预置', value: true },
        { label: '非预置', value: false },
      ],
    },
  },
  description: { label: '描述', filter: { type: 'string' } },
};

const EDIT_KEY = componentKeys.basicDataEdit;
const ROOT_KEY = 'basic-data-root';

const toTreeNode = (node: BasicDataTreeNode): DataNode => ({
  key: node.key,
  title: node.name,
  children: node.children.map(toTreeNode),
});

const filterTree = (nodes: BasicDataTreeNode[], keyword: string): BasicDataTreeNode[] => {
  if (!keyword.trim()) return nodes;
  const normalized = keyword.trim().toLowerCase();
  return nodes.flatMap((node) => {
    const children = filterTree(node.children, normalized);
    return node.name.toLowerCase().includes(normalized) || children.length > 0
      ? [{ ...node, children }]
      : [];
  });
};

const BasicDataListPage = (props: PageComponentProps) => {
  const feedback = useOperationFeedback();
  const confirmOperation = useOperationConfirm();
  const queryClient = useQueryClient();
  const [selectedKey, setSelectedKey] = useState<string>();
  const [categoryModalOpen, setCategoryModalOpen] = useState(false);
  const [treeKeyword, setTreeKeyword] = useState('');
  const [editingCategoryId, setEditingCategoryId] = useState<string | null>(null);
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const openAddNewTab = useWorkbenchStore((state) => state.openAddNewTab);

  const treeQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: basicDataQueryKeys.tree(),
    queryFn: basicDataApi.categoryTree,
  });
  const flatNodes = useMemo(
    () => treeQuery.data?.flatMap((domain) => [domain, ...domain.children]) ?? [],
    [treeQuery.data],
  );
  const selectedNode = flatNodes.find((node) => node.key === selectedKey);
  const selectedCategoryId = selectedNode?.type === 'category' ? selectedNode.id : undefined;
  const treeError = getBlockingQueryError(treeQuery);
  const selectedDomainId =
    selectedNode?.type === 'domain'
      ? selectedNode.id
      : treeQuery.data?.find((domain) =>
          domain.children.some((category) => category.id === selectedCategoryId),
        )?.id;

  const {
    records,
    total,
    pageNum,
    pageSize,
    query,
    onSearch,
    onPageChange,
    onRefresh,
    resetPage,
    selectionScope,
    columnQueryProps,
  } = useListPageQuery({
    // 根节点和领域节点只用于分类维护，选择具体分类后才查询资料。
    enabled: Boolean(selectedCategoryId) && !treeError,
    queryKey: basicDataQueryKeys.list({ categoryId: selectedCategoryId }),
    queryFn: (params) => basicDataApi.listPage({ ...params, categoryId: selectedCategoryId }),
  });
  const { selectedRowKeys, setSelectedRowKeys, selectedRecords } = useListSelection(
    records,
    selectionScope,
  );
  const refreshAll = async () => {
    setSelectedRowKeys([]);
    await queryClient.invalidateQueries({ queryKey: basicDataQueryKeys.all });
  };
  const enabledMutation = useEnabledMutation(basicDataApi.setEnabled, refreshAll);
  const deleteMutation = useCommandMutation({
    mutationFn: ({ id, version }: { id: string; version: number }) =>
      basicDataApi.delete(id, version),
    successMessage: '删除成功',
    onSuccess: refreshAll,
  });
  const deleteCategoryMutation = useCommandMutation({
    mutationFn: ({ id, version }: { id: string; version: number }) =>
      basicDataApi.deleteCategory(id, version),
    successMessage: '分类删除成功',
    onSuccess: async () => {
      setSelectedKey(undefined);
      resetPage();
      await refreshAll();
    },
  });

  const columns: ColumnsType<BasicDataListVO> = [
    {
      ellipsis: true,
      title: '编码',
      dataIndex: 'number',
      width: 150,
      render: (text, record) => (
        <Button
          type="link"
          size="small"
          onClick={() => openBillTab(props.appNumber, EDIT_KEY, record.id, OperationType.EDIT)}
        >
          {text}
        </Button>
      ),
    },
    { ellipsis: true, title: '名称', dataIndex: 'name', width: 180 },
    { title: '长名称', dataIndex: 'namePath', ellipsis: true },
    { title: '长编码', dataIndex: 'numberPath', width: 220, ellipsis: true },
    { ellipsis: true, title: '级次', dataIndex: 'level', width: 72 },
    {
      ellipsis: true,
      title: '叶子节点',
      dataIndex: 'isLeaf',
      width: 92,
      render: (value) => (value ? '是' : '否'),
    },
    {
      ellipsis: true,
      title: '状态',
      dataIndex: 'enabled',
      width: 80,
      render: (value) => (value ? <Tag color="green">启用</Tag> : <Tag>停用</Tag>),
    },
    {
      ellipsis: true,
      title: '系统预置',
      dataIndex: 'systemPreset',
      width: 92,
      render: (value) => (value ? '是' : '否'),
    },
    { title: '描述', dataIndex: 'description', width: 200, ellipsis: true },
  ];

  const treePanel = (
    <ListTreePanel
      header={
        <div className="sm-basic-data-tree-toolbar">
          <Input.Search
            placeholder="搜索名称"
            allowClear
            className="sm-basic-data-tree-search"
            onChange={(event) => setTreeKeyword(event.target.value)}
          />
          <div className="sm-basic-data-tree-actions">
            <PermissionActions
              prefix={basicDataAccess.prefix}
              actions={[
                {
                  key: 'add-category',
                  label: <PlusOutlined />,
                  permission: basicDataAccess.permissions.save,
                  disabled: !selectedDomainId,
                  onClick: () => {
                    setEditingCategoryId(null);
                    setCategoryModalOpen(true);
                  },
                },
                {
                  key: 'edit-category',
                  label: <EditOutlined />,
                  permission: basicDataAccess.permissions.save,
                  disabled: selectedNode?.type !== 'category',
                  onClick: () => {
                    setEditingCategoryId(selectedCategoryId ?? null);
                    setCategoryModalOpen(true);
                  },
                },
                {
                  key: 'delete-category',
                  label: <DeleteOutlined />,
                  permission: basicDataAccess.permissions.delete,
                  danger: true,
                  disabled: selectedNode?.type !== 'category',
                  onClick: async () => {
                    if (!selectedCategoryId) return;
                    const category = await basicDataApi.categoryDetail(selectedCategoryId);
                    void confirmOperation({
                      type: 'delete',
                      title: '确认删除基础资料分类？',
                      description: `${category.number} - ${category.name}`,
                      confirmText: '删除',
                      onConfirm: () =>
                        deleteCategoryMutation.mutateAsync({
                          id: category.id,
                          version: category.version,
                        }),
                    });
                  },
                },
              ]}
            />
          </div>
        </div>
      }
    >
      <ListTree
        virtual={false}
        blockNode
        defaultExpandedKeys={[ROOT_KEY]}
        selectedKeys={selectedNode ? [selectedNode.key] : []}
        treeData={[
          {
            key: ROOT_KEY,
            title: '基础资料',
            children: filterTree(treeQuery.data ?? [], treeKeyword).map(toTreeNode),
          },
        ]}
        onSelect={(keys) => {
          const nextKey = String(keys[0]);
          if (nextKey === selectedKey) return;
          setSelectedKey(nextKey);
          resetPage();
          setSelectedRowKeys([]);
        }}
      />
    </ListTreePanel>
  );

  return (
    <>
      <ListPage<BasicDataListVO>
        {...props}
        title="基础资料"
        access={basicDataAccess}
        treePanel={treePanel}
        loading={query.isLoading || treeQuery.isLoading}
        error={treeError ?? getBlockingQueryError(query)}
        onRetry={() => (treeError ? treeQuery.refetch() : onRefresh())}
        tableNotice={
          !treeQuery.isLoading && !selectedCategoryId
            ? { key: 'select-category', title: '请选择左侧分类，查看该分类下的基础资料。' }
            : undefined
        }
        total={total}
        pageNum={pageNum}
        pageSize={pageSize}
        quickSearchPlaceholder="搜索编码/名称/长名称"
        onAddNew={() => {
          if (!selectedCategoryId) {
            void feedback.warning('请先选择基础资料分类');
            return;
          }
          openAddNewTab(props.appNumber, EDIT_KEY, {
            categoryId: selectedCategoryId,
          });
        }}
        onEnable={() => enabledMutation.mutate({ ids: selectedRowKeys.map(String), enabled: true })}
        onDisable={() =>
          enabledMutation.mutate({ ids: selectedRowKeys.map(String), enabled: false })
        }
        enabledCommandLoading={enabledMutation.isPending}
        toolbarActions={[
          { builtin: 'add' },
          { builtin: 'enable' },
          { builtin: 'disable' },
          { builtin: 'refresh' },
          {
            key: 'delete',
            label: '删除',
            permission: basicDataAccess.permissions.delete,
            danger: true,
            disabled: selectedRecords.length !== 1,
            loading: deleteMutation.isPending,
            onClick: () => {
              const record = selectedRecords[0];
              if (!record) return;
              void confirmOperation({
                type: 'delete',
                title: '确认删除基础资料？',
                description: `${record.number} - ${record.name}`,
                confirmText: '删除',
                onConfirm: () =>
                  deleteMutation.mutateAsync({ id: record.id, version: record.version }),
              });
            },
          },
        ]}
        onRefresh={() => Promise.all([onRefresh(), treeQuery.refetch()])}
        onQuickSearch={onSearch}
        onPageChange={onPageChange}
        rowKey="id"
        columns={columns}
        expandedFilterFields={['enabled']}
        columnFeatures={columnFeatures}
        {...columnQueryProps}
        dataSource={records}
        selectMode="checkbox"
        selectedRowKeys={selectedRowKeys}
        onSelectChange={setSelectedRowKeys}
      />
      <BasicDataCategoryEditModal
        open={categoryModalOpen}
        categoryId={editingCategoryId}
        domainId={selectedDomainId}
        onClose={() => setCategoryModalOpen(false)}
        onSaved={async () => {
          setCategoryModalOpen(false);
          await refreshAll();
        }}
      />
    </>
  );
};

export default BasicDataListPage;
