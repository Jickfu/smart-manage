import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { formatOperationTargets } from '@/domain/common/component/formatOperationTargets';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useCallback, useMemo, useState } from 'react';
import { Button, Tag } from 'antd';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import type { ColumnsType } from 'antd/es/table';
import type { DataNode } from 'antd/es/tree';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import ListFilterSummary from '@/domain/common/page/list/ListFilterSummary';
import ListPage from '@/domain/common/page/list/ListPage';
import ListTreePanel from '@/domain/common/page/list/ListTreePanel';
import ListTree from '@/domain/common/page/list/ListTree';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useMenuDeleteMutation } from './useMenuDeleteMutation';
import { useWorkbenchStore } from '@/stores/workbench';
import type { PageComponentProps } from '@/domain/common/page/types';
import { OperationType } from '@/domain/common/page/types';
import { menuApi } from './api';
import { menuQueryKeys } from './queryKeys';
import type { MenuCatalogNodeVO, MenuCommandTarget, MenuTreeVO } from './types';
import { cancelInitialMenuReads, menuMutationKeys } from './menuMutationKeys';
import { menuAccess } from './permissions';
import {
  serializeListFilters,
  type ListColumnFeatures,
  type ListFilterCondition,
} from '@/domain/common/page/list/listQuery';

const columnFeatures: ListColumnFeatures = {
  number: { label: '编码', filter: { type: 'string' } },
  name: { label: '名称', filter: { type: 'string' } },
  level: {
    label: '层级',
    filter: {
      type: 'enum',
      options: [
        { label: '分组', value: 'CATEGORY' },
        { label: '页面', value: 'PAGE' },
      ],
    },
  },
  path: { label: '路径', filter: { type: 'string' } },
  component: { label: '组件', filter: { type: 'string' } },
  targetType: {
    label: '页面目标',
    filter: {
      type: 'enum',
      options: [
        { label: '内部页面', value: 'INTERNAL_PAGE' },
        { label: '外部链接', value: 'EXTERNAL_LINK' },
      ],
    },
  },
  externalUrl: { label: '外部链接', filter: { type: 'string' } },
  externalOpenMode: {
    label: '打开方式',
    filter: {
      type: 'enum',
      options: [
        { label: '新浏览器标签页', value: 'NEW_TAB' },
        { label: '工作台内嵌页', value: 'IFRAME' },
      ],
    },
  },
  sort: { label: '排序', filter: { type: 'number' } },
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
};

/** 菜单编辑页 componentKey */
const MENU_EDIT_KEY = 'sys/base/menu/edit';
const ROOT_NODE_KEY = '__all__';

type MenuScope = { type: 'root' } | { type: 'domain'; id: string } | { type: 'app'; id: string };

/** 树节点 key 格式：domain:{domainId} | app:{appId}。 */
function nodeKey(prefix: 'domain' | 'app', id: string) {
  return `${prefix}:${id}`;
}

function toTreeNode(node: MenuCatalogNodeVO): DataNode {
  const prefix = node.type === 'APPLICATION' ? 'app' : node.type.toLowerCase();
  return {
    key: nodeKey(prefix as 'domain' | 'app', node.id),
    title: node.name,
    isLeaf: node.type === 'APPLICATION',
    children: node.children.map(toTreeNode),
  };
}

const isSelectable = (record: MenuTreeVO) => !record.contextOnly;
const toTarget = ({ id, version }: MenuTreeVO): MenuCommandTarget => ({ id, version });
const targetLabel = (record: MenuTreeVO) => `${record.appName} / ${record.number} — ${record.name}`;

/** 功能详情重复定位复用列表页签，每次定位重新初始化查询和勾选。 */
export default function MenuListPage(props: PageComponentProps) {
  return <MenuList key={props.context?.revision} {...props} />;
}

function MenuList(props: PageComponentProps) {
  const queryClient = useQueryClient();
  const confirmOperation = useOperationConfirm();
  const { can } = usePermissionAccess(menuAccess.prefix);
  const canView = can(menuAccess.permissions.detail);
  const canEdit = can(menuAccess.permissions.save);
  const [featureId, setFeatureId] = useState(props.context?.featureId);
  const [selectedScope, setSelectedScope] = useState<MenuScope>({ type: 'root' });
  const [keyword, setKeyword] = useState('');
  const [pageNum, setPageNum] = useState(1);
  const [pageSize, setPageSize] = useState(20);
  const [columnFilters, setColumnFilters] = useState<ListFilterCondition[]>([]);
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const openAddNewTab = useWorkbenchStore((state) => state.openAddNewTab);

  const catalogQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: menuQueryKeys.catalog(),
    queryFn: menuApi.catalog,
    staleTime: 5 * 60 * 1000,
  });

  // 只有成功更新目录、确认范围已移除后才回根节点，查询失败不丢弃原筛选。
  const scopeMissing =
    catalogQuery.isSuccess &&
    selectedScope.type !== 'root' &&
    !catalogQuery.data.some((domain) =>
      selectedScope.type === 'domain'
        ? domain.id === selectedScope.id
        : domain.children.some((app) => app.id === selectedScope.id),
    );
  if (scopeMissing) {
    setSelectedScope({ type: 'root' });
    setPageNum(1);
  }
  const treeQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: menuQueryKeys.treeList({
      type: selectedScope.type,
      id: selectedScope.type === 'root' ? '' : selectedScope.id,
      featureId,
      keyword,
      filters: serializeListFilters(columnFilters),
    }),
    queryFn: () =>
      menuApi.listTree({
        domainId: selectedScope.type === 'domain' ? selectedScope.id : undefined,
        appId: selectedScope.type === 'app' ? selectedScope.id : undefined,
        featureId,
        keyword: keyword || undefined,
        filters: serializeListFilters(columnFilters),
      }),
  });
  const records = useMemo(() => treeQuery.data ?? [], [treeQuery.data]);
  // 菜单在本地分页，删除末页记录后同样回到最后一个有效页。
  const lastPage = Math.max(1, Math.ceil(records.length / pageSize));
  if (treeQuery.isSuccess && pageNum > lastPage) setPageNum(lastPage);
  const pagedRecords = useMemo(
    () => records.slice((pageNum - 1) * pageSize, pageNum * pageSize),
    [pageNum, pageSize, records],
  );

  const selectableRecords = useMemo(
    () => records.flatMap((record) => [record, ...(record.children ?? [])]).filter(isSelectable),
    [records],
  );
  const selection = useListSelection(selectableRecords, {
    key: JSON.stringify([selectedScope, featureId, keyword, columnFilters]),
    updatedAt: treeQuery.dataUpdatedAt,
    total: treeQuery.isSuccess && !treeQuery.isFetching ? selectableRecords.length : undefined,
    blocked: Boolean(getBlockingQueryError(treeQuery) || getBlockingQueryError(catalogQuery)),
  });
  // 此树一次加载全部页。选中对象被移除或变成展示行时丢弃旧选择。
  // 不把交集写回新快照，否则会覆盖列表在切换缓存范围或总数变化时的清空操作。
  const selectedIds = new Set(selection.selectedRowKeys);
  const selectedRecords = selectableRecords.filter((record) => selectedIds.has(record.id));
  const selectedRowKeys = selectedRecords.map((record) => record.id);
  const { setSelectedRowKeys } = selection;
  if (treeQuery.isSuccess && selectedRowKeys.length !== selection.selectedRowKeys.length) {
    selection.clearSelection();
  }

  const deleteMutation = useMenuDeleteMutation(selection.retainFailed);
  const enabledMutation = useCommandMutation({
    mutationFn: ({ items, enabled }: { items: MenuCommandTarget[]; enabled: boolean }) =>
      menuApi.setEnabled(items, enabled),
    successMessage: ({ enabled }) => (enabled ? '启用成功' : '禁用成功'),
    onSuccess: async (_, { items }) => {
      setSelectedRowKeys([]);
      const keys = menuMutationKeys(items.map((item) => item.id));
      await cancelInitialMenuReads(queryClient, keys);
      await refreshEditQueries(queryClient, keys);
    },
  });

  const handleRefresh = useCallback(async () => {
    // 菜单管理是左树右表聚合页面，手动刷新必须同步更新两侧数据。
    await Promise.all([catalogQuery.refetch(), treeQuery.refetch()]);
  }, [catalogQuery, treeQuery]);

  const treeData: DataNode[] = useMemo(
    () => [
      {
        key: ROOT_NODE_KEY,
        title: '全部菜单',
        children: catalogQuery.data?.map(toTreeNode) ?? [],
      },
    ],
    [catalogQuery.data],
  );

  const handleTreeSelect = useCallback((keys: React.Key[]) => {
    const key = keys.length === 0 ? ROOT_NODE_KEY : String(keys[0]);
    setPageNum(1);
    if (key === ROOT_NODE_KEY) {
      setSelectedScope({ type: 'root' });
      return;
    }

    const separatorIndex = key.indexOf(':');
    const type = key.slice(0, separatorIndex);
    const id = key.slice(separatorIndex + 1);
    if (type === 'domain') {
      setSelectedScope({ type: 'domain', id });
    } else if (type === 'app') {
      setSelectedScope({ type: 'app', id });
    }
  }, []);

  const handleOpenEdit = useCallback(
    (id: string) => {
      openBillTab(
        props.appNumber,
        MENU_EDIT_KEY,
        id,
        canEdit ? OperationType.EDIT : OperationType.VIEW,
      );
    },
    [props.appNumber, openBillTab, canEdit],
  );

  const handleOpenAdd = useCallback(() => {
    openAddNewTab(props.appNumber, MENU_EDIT_KEY);
  }, [props.appNumber, openAddNewTab]);

  const handleDelete = () => {
    if (!selectedRecords.length || enabledMutation.isPending || deleteMutation.isPending) return;
    // 只重排显式选中的目标，未选子页仍由后端阻止删除其分组。
    const ordered = [...selectedRecords].sort((left, right) => right.level - left.level);
    const targets = ordered.map(toTarget);
    void confirmOperation({
      type: 'delete',
      title: '确认删除',
      description: `将逐项删除以下菜单，未选中的子页面不会被删除。\n${formatOperationTargets(ordered.map(targetLabel))}`,
      confirmText: '删除',
      cancelText: '取消',
      onConfirm: () => deleteMutation.mutateAsync(targets),
    });
  };

  const handleEnabled = (enabled: boolean) => {
    if (!selectedRecords.length || enabledMutation.isPending || deleteMutation.isPending) return;
    const command = { items: selectedRecords.map(toTarget), enabled };
    const groups = selectedRecords.filter((record) => record.level === 0);
    if (selectedRecords.length === 1 && (enabled || !groups.length)) {
      enabledMutation.mutate(command);
      return;
    }
    const action = enabled ? '启用' : '禁用';
    const childCount = groups.reduce((total, group) => total + group.childCount, 0);
    const impact =
      !enabled && groups.length
        ? `\n查询时所选分组共含 ${childCount} 个子页面（含已禁用页面）。禁用分组后，所有组内页面均无法从导航和快速发起进入。`
        : '';
    void confirmOperation({
      type: enabled ? 'normal' : 'warning',
      title: `确认${action}菜单`,
      description: `将${action}以下菜单。\n${formatOperationTargets(selectedRecords.map(targetLabel))}${impact}`,
      confirmText: action,
      onConfirm: () => enabledMutation.mutateAsync(command),
    });
  };

  const columns: ColumnsType<MenuTreeVO> = [
    {
      title: '编码',
      dataIndex: 'number',
      ellipsis: true,
      render: (text, record) =>
        canView ? (
          <Button type="link" size="small" onClick={() => handleOpenEdit(record.id)}>
            {text || '-'}
          </Button>
        ) : (
          text
        ),
    },
    { title: '名称', dataIndex: 'name', ellipsis: true },
    { ellipsis: true, title: '所属应用', dataIndex: 'appName', width: 100 },
    {
      ellipsis: true,
      title: '层级',
      dataIndex: 'level',
      width: 80,
      render: (value, record) =>
        record.contextOnly ? (
          <Tag>仅定位</Tag>
        ) : value === 0 ? (
          <Tag color="blue">分组</Tag>
        ) : (
          <Tag color="green">页面</Tag>
        ),
    },
    { title: '路径', dataIndex: 'path', width: 180, ellipsis: true },
    {
      ellipsis: true,
      title: '页面目标',
      dataIndex: 'targetType',
      width: 100,
      render: (value) =>
        value === 'EXTERNAL_LINK' ? (
          <Tag color="orange">外部链接</Tag>
        ) : value === 'INTERNAL_PAGE' ? (
          <Tag color="blue">内部页面</Tag>
        ) : (
          '-'
        ),
    },
    { title: '外部链接', dataIndex: 'externalUrl', width: 220, ellipsis: true },
    {
      ellipsis: true,
      title: '打开方式',
      dataIndex: 'externalOpenMode',
      width: 130,
      render: (value) =>
        value === 'NEW_TAB' ? '新浏览器标签页' : value === 'IFRAME' ? '工作台内嵌页' : '-',
    },
    { title: '组件', dataIndex: 'component', ellipsis: true },
    { ellipsis: true, title: '排序', dataIndex: 'sort', width: 60 },
    {
      ellipsis: true,
      title: '状态',
      dataIndex: 'enabled',
      width: 80,
      render: (value) => (value ? <Tag color="green">启用</Tag> : <Tag>停用</Tag>),
    },
  ];

  const loading = treeQuery.isLoading || catalogQuery.isLoading;
  const error = getBlockingQueryError(treeQuery) || getBlockingQueryError(catalogQuery);

  const treePanel = (
    <ListTreePanel>
      <ListTree
        virtual={false}
        treeData={treeData}
        showLine={false}
        blockNode
        defaultExpandedKeys={[ROOT_NODE_KEY]}
        selectedKeys={[
          selectedScope.type === 'root'
            ? ROOT_NODE_KEY
            : nodeKey(selectedScope.type, selectedScope.id),
        ]}
        onSelect={handleTreeSelect}
      />
    </ListTreePanel>
  );

  return (
    <ListPage<MenuTreeVO>
      {...props}
      title="菜单"
      access={menuAccess}
      loading={loading}
      error={error as Error | null}
      onRetry={() => {
        if (treeQuery.isError) treeQuery.refetch();
        if (catalogQuery.isError) catalogQuery.refetch();
      }}
      total={records.length}
      pageNum={pageNum}
      pageSize={pageSize}
      quickSearchPlaceholder="搜索编码/名称/路径/外部链接"
      filterSummary={
        <>
          {featureId && (
            <ListFilterSummary
              items={[
                {
                  key: 'feature',
                  label: `所属功能：${props.context?.featureName || featureId}`,
                  onRemove: () => {
                    setFeatureId(undefined);
                    setPageNum(1);
                  },
                },
              ]}
            />
          )}
          {keyword ? `关键字：${keyword}` : null}
        </>
      }
      treePanel={treePanel}
      onAddNew={handleOpenAdd}
      onDelete={handleDelete}
      onEnable={() => handleEnabled(true)}
      onDisable={() => handleEnabled(false)}
      enabledCommandLoading={enabledMutation.isPending}
      onRefresh={handleRefresh}
      onQuickSearch={(value) => {
        setSelectedRowKeys([]);
        setKeyword(value);
        setPageNum(1);
      }}
      onPageChange={(nextPageNum, nextPageSize) => {
        setPageNum(nextPageNum);
        setPageSize(nextPageSize);
      }}
      rowKey="id"
      columns={columns}
      expandedFilterFields={['enabled', 'targetType']}
      columnFeatures={columnFeatures}
      columnFilters={columnFilters}
      onColumnFiltersChange={(filters) => {
        setColumnFilters(filters);
        setSelectedRowKeys([]);
        setPageNum(1);
      }}
      dataSource={pagedRecords}
      selectMode="checkbox"
      isRowSelectable={isSelectable}
      selectedRowKeys={selectedRowKeys}
      onSelectChange={setSelectedRowKeys}
      rowClassName={(record) =>
        record.level === 0 ? 'sm-list-row-tone-alternate' : 'sm-list-row-tone-base'
      }
      tableStateKey={`${treeQuery.dataUpdatedAt}:${pageNum}:${pageSize}`}
      expandable={{
        childrenColumnName: 'children',
        // 勾选列与序号列位于编码列之前，展开按钮固定放入编码列，避免挤压序号。
        expandIconColumnIndex: 3,
        defaultExpandedRowKeys: pagedRecords.map((record) => record.id),
        rowExpandable: (record) => record.level === 0,
      }}
    />
  );
}
