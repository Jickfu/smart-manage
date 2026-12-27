import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { formatOperationTargets } from '@/domain/common/component/formatOperationTargets';
import { useMemo, useState } from 'react';
import { Button, Input, Tag } from 'antd';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import type { ColumnsType } from 'antd/es/table';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import ListPage from '@/domain/common/page/list/ListPage';
import ListTreePanel from '@/domain/common/page/list/ListTreePanel';
import ListTree from '@/domain/common/page/list/ListTree';
import { PermissionActions } from '@/domain/common/page/access/PermissionActions';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import { numberRuleQueryKeys } from '@/domain/sys/base/numberRule/queryKeys';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { basicDataApi } from './api';
import BasicDataCategoryEditModal from './BasicDataCategoryEditModal';
import { basicDataAccess } from './permissions';
import { basicDataQueryKeys } from './queryKeys';
import type { BasicDataDomainNode, BasicDataListVO, BasicDataTarget } from './types';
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

const filterTree = (domains: BasicDataDomainNode[], keyword: string) => {
  const search = keyword.trim().toLowerCase();
  if (!search) return domains;
  return domains.flatMap((domain) => {
    if (domain.name.toLowerCase().includes(search)) return [domain];
    const children = domain.children.filter(
      (item) =>
        item.name.toLowerCase().includes(search) || item.number.toLowerCase().includes(search),
    );
    return children.length ? [{ ...domain, children }] : [];
  });
};

// 编号规则显式定位可反复进入同一个列表页签，普通页签激活仍保留筛选。
const BasicDataListPage = (props: PageComponentProps) => (
  <BasicDataList key={props.context?.revision} {...props} />
);

const BasicDataList = (props: PageComponentProps) => {
  const { can } = usePermissionAccess(basicDataAccess.prefix);
  const canView = can(basicDataAccess.permissions.detail);
  const canSave = can(basicDataAccess.permissions.save);
  const confirmOperation = useOperationConfirm();
  const queryClient = useQueryClient();
  const [selectedKey, setSelectedKey] = useState(
    props.context?.categoryId ? `category:${props.context.categoryId}` : ROOT_KEY,
  );
  const [categoryEditor, setCategoryEditor] = useState<{
    domain: BasicDataDomainNode;
    categoryId: string | null;
  }>();
  const [treeKeyword, setTreeKeyword] = useState('');
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const openAddNewTab = useWorkbenchStore((state) => state.openAddNewTab);

  const treeQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: basicDataQueryKeys.tree(),
    queryFn: basicDataApi.categoryTree,
  });
  const domains = useMemo(
    () => filterTree(treeQuery.data ?? [], treeKeyword),
    [treeQuery.data, treeKeyword],
  );
  const selectedDomain = domains.find(
    (domain) =>
      domain.key === selectedKey ||
      domain.children.some((category) => category.key === selectedKey),
  );
  const category = selectedDomain?.children.find((item) => item.key === selectedKey);
  const selectedCategoryId = category?.id;
  const treeError = getBlockingQueryError(treeQuery);

  // 搜索隐藏、改名或删除了原选择时，清空范围，清除关键词也不恢复旧目标。
  if (treeQuery.isSuccess && !treeQuery.isFetching && selectedKey !== ROOT_KEY && !selectedDomain)
    setSelectedKey(ROOT_KEY);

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
  const {
    selectedRowKeys,
    setSelectedRowKeys,
    selectedRecords,
    clearSelection,
    singleSelectedRecord,
  } = useListSelection(records, {
    ...selectionScope,
    blocked: selectionScope.blocked || !category || Boolean(treeError),
  });
  const refreshData = async () => {
    clearSelection();
    await refreshEditQueries(queryClient, [basicDataQueryKeys.all]);
  };
  const refreshCategories = async () => {
    clearSelection();
    await refreshEditQueries(queryClient, [
      basicDataQueryKeys.all,
      numberRuleQueryKeys.lists(),
      numberRuleQueryKeys.details(),
      numberRuleQueryKeys.usages(),
    ]);
  };
  const enabledMutation = useCommandMutation({
    mutationFn: ({ items, enabled }: { items: BasicDataTarget[]; enabled: boolean }) =>
      basicDataApi.setEnabled(items, enabled),
    successMessage: ({ enabled }) => (enabled ? '启用成功' : '禁用成功'),
    onSuccess: refreshData,
  });
  const changeEnabled = (enabled: boolean) => {
    const items = selectedRecords.map(({ id, version }) => ({ id, version }));
    if (!items.length) return;
    const action = enabled ? '启用' : '禁用';
    const impact =
      !enabled && selectedRecords.some((item) => !item.isLeaf)
        ? '\n禁用上级资料后，其下级资料也不能用于业务选择。'
        : '';
    void confirmOperation({
      type: enabled ? 'normal' : 'warning',
      title: `确认${action}基础资料？`,
      description:
        formatOperationTargets(selectedRecords.map((item) => `${item.number} - ${item.name}`)) +
        impact,
      confirmText: action,
      onConfirm: () => enabledMutation.mutateAsync({ items, enabled }),
    });
  };
  const deleteMutation = useCommandMutation({
    mutationFn: ({ id, version }: { id: string; version: number }) =>
      basicDataApi.delete(id, version),
    successMessage: '删除成功',
    onSuccess: refreshData,
  });
  const categoryEnabledMutation = useCommandMutation({
    mutationFn: ({ target, enabled }: { target: BasicDataTarget; enabled: boolean }) =>
      basicDataApi.setCategoryEnabled(target, enabled),
    successMessage: ({ enabled }) => (enabled ? '分类启用成功' : '分类禁用成功'),
    onSuccess: refreshCategories,
  });
  const deleteCategoryMutation = useCommandMutation({
    mutationFn: ({ id, version }: { id: string; version: number }) =>
      basicDataApi.deleteCategory(id, version),
    successMessage: '分类删除成功',
    onSuccess: refreshCategories,
  });

  const columns: ColumnsType<BasicDataListVO> = [
    {
      ellipsis: true,
      title: '编码',
      dataIndex: 'number',
      width: 150,
      render: (text, record) =>
        canView ? (
          <Button
            type="link"
            size="small"
            onClick={() =>
              openBillTab(
                props.appNumber,
                EDIT_KEY,
                record.id,
                canSave ? OperationType.EDIT : OperationType.VIEW,
              )
            }
          >
            {text}
          </Button>
        ) : (
          text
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

  const categoryAction = category?.enabled ? '禁用' : '启用';
  const treePanel = (
    <ListTreePanel
      header={
        <div className="sm-basic-data-tree-toolbar">
          <Input.Search
            placeholder="搜索分类编码或名称"
            allowClear
            value={treeKeyword}
            onChange={(event) => {
              setTreeKeyword(event.target.value);
              clearSelection();
              resetPage();
            }}
          />
          <div className="sm-basic-data-tree-actions" role="group" aria-label="分类管理">
            <PermissionActions
              prefix={basicDataAccess.prefix}
              grouped={false}
              actions={[
                {
                  key: 'add-category',
                  label: '新增',
                  permission: basicDataAccess.permissions.save,
                  disabled: !selectedDomain,
                  onClick: () => {
                    if (selectedDomain)
                      setCategoryEditor({ domain: selectedDomain, categoryId: null });
                  },
                },
                {
                  key: 'edit-category',
                  label: canSave ? '编辑' : '查看',
                  permission: basicDataAccess.permissions.detail,
                  disabled: !category,
                  onClick: () => {
                    if (selectedDomain && category)
                      setCategoryEditor({ domain: selectedDomain, categoryId: category.id });
                  },
                },
                {
                  key: 'enable-category',
                  label: categoryAction,
                  permission: category?.enabled
                    ? basicDataAccess.permissions.disable
                    : basicDataAccess.permissions.enable,
                  disabled: !category,
                  loading: categoryEnabledMutation.isPending,
                  onClick: () => {
                    if (!category) return;
                    const target = { id: category.id, version: category.version };
                    void confirmOperation({
                      type: category.enabled ? 'warning' : 'normal',
                      title: `确认${categoryAction}基础资料分类？`,
                      description:
                        `${category.number} - ${category.name}` +
                        (category.enabled
                          ? '\n禁用后，该分类下的所有资料都不能用于业务选择。'
                          : ''),
                      confirmText: categoryAction,
                      onConfirm: () =>
                        categoryEnabledMutation.mutateAsync({ target, enabled: !category.enabled }),
                    });
                  },
                },
                {
                  key: 'delete-category',
                  label: '删除',
                  permission: basicDataAccess.permissions.delete,
                  danger: true,
                  disabled: !category || category.systemPreset,
                  loading: deleteCategoryMutation.isPending,
                  onClick: () => {
                    if (!category) return;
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
        defaultExpandedKeys={selectedDomain ? [ROOT_KEY, selectedDomain.key] : [ROOT_KEY]}
        selectedKeys={[selectedKey]}
        searchKeyword={treeKeyword}
        treeData={[
          {
            key: ROOT_KEY,
            title: '基础资料',
            children: domains.map((domain) => ({
              key: domain.key,
              title: domain.name,
              children: domain.children.map((item) => ({
                key: item.key,
                title: item.enabled ? item.name : `${item.name}（已禁用）`,
                isLeaf: true,
              })),
            })),
          },
        ]}
        onSelect={(keys) => {
          const nextKey = String(keys[0]);
          if (nextKey === selectedKey) return;
          setSelectedKey(nextKey);
          resetPage();
          clearSelection();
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
        onEnable={() => changeEnabled(true)}
        onDisable={() => changeEnabled(false)}
        enabledCommandLoading={enabledMutation.isPending}
        toolbarActions={[
          {
            key: 'add',
            label: '新增',
            permission: basicDataAccess.permissions.save,
            disabled: !selectedCategoryId,
            onClick: () => {
              if (selectedCategoryId)
                openAddNewTab(props.appNumber, EDIT_KEY, { categoryId: selectedCategoryId });
            },
          },
          { builtin: 'enable' },
          { builtin: 'disable' },
          { builtin: 'refresh' },
          {
            key: 'delete',
            label: '删除',
            permission: basicDataAccess.permissions.delete,
            danger: true,
            disabled:
              !singleSelectedRecord ||
              singleSelectedRecord.systemPreset ||
              !singleSelectedRecord.isLeaf,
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
        onRefresh={() => {
          clearSelection();
          onRefresh();
          void treeQuery.refetch();
        }}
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
      {categoryEditor && (categoryEditor.categoryId ? canView : canSave) && (
        <BasicDataCategoryEditModal
          open
          categoryId={categoryEditor.categoryId}
          domain={categoryEditor.domain}
          readOnly={!canSave}
          onClose={() => setCategoryEditor(undefined)}
          onSaved={async () => {
            setCategoryEditor(undefined);
            await refreshCategories();
          }}
        />
      )}
    </>
  );
};

export default BasicDataListPage;
