import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useState, useMemo } from 'react';
import { Tag, Button } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import type { DataNode } from 'antd/es/tree';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import ListPage from '@/domain/common/page/list/ListPage';
import ListTreePanel from '@/domain/common/page/list/ListTreePanel';
import ListTree from '@/domain/common/page/list/ListTree';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { useEnabledMutation } from '@/domain/common/page/command/useEnabledMutation';
import { useWorkbenchStore } from '@/stores/workbench';
import { OperationType } from '@/domain/common/page/types';
import { fetchAppsAll, appApi } from './api';
import { appQueryKeys } from './queryKeys';
import { appEnabledKeys, refreshAppQueries } from './appMutationKeys';
import type { AppListVO } from './types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { appAccess } from './permissions';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';

const columnFeatures: ListColumnFeatures = {
  number: { label: '编码', filter: { type: 'string' }, sorter: true },
  name: { label: '名称', filter: { type: 'string' }, sorter: true },
  domainName: { label: '所属领域', filter: { type: 'string' } },
  seq: { label: '排序', filter: { type: 'number' }, sorter: true },
  enabled: {
    label: '状态',
    filter: {
      type: 'boolean',
      options: [
        { label: '启用', value: true },
        { label: '停用', value: false },
      ],
    },
    sorter: true,
  },
  description: { label: '描述', filter: { type: 'string' } },
  createTime: { label: '创建时间', filter: { type: 'date' }, sorter: true },
};

/** 应用编辑页 componentKey */
const APP_EDIT_KEY = 'sys/base/app/edit';

/** 应用列表页 — 左树（领域）右表（应用） */
const AppListPage = (props: PageComponentProps) => {
  const client = useQueryClient();
  const canView = usePermissionAccess(appAccess.prefix).can(appAccess.permissions.detail);
  const [selectedDomainId, setSelectedDomainId] = useState<string | undefined>(undefined);
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const openAddNewTab = useWorkbenchStore((state) => state.openAddNewTab);

  // 左侧树数据
  const treeQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: appQueryKeys.domainAppsAll(),
    queryFn: fetchAppsAll,
    staleTime: 5 * 60 * 1000,
  });

  const treeData: DataNode[] = useMemo(
    () => [
      {
        key: 'root',
        title: '全部领域',
        children:
          treeQuery.data?.map((domain) => ({
            key: domain.id,
            title: domain.name,
            isLeaf: true,
          })) ?? [],
      },
    ],
    [treeQuery.data],
  );

  // 右侧列表
  const {
    records,
    total,
    pageNum,
    pageSize,
    keyword,
    query,
    onSearch,
    onPageChange,
    resetPage,
    selectionScope,
    columnQueryProps,
  } = useListPageQuery({
    queryKey: appQueryKeys.list({ domainId: selectedDomainId }),
    queryFn: (params) =>
      appApi.listPage({
        ...params,
        domainId: selectedDomainId,
      }),
  });
  const { selectedRowKeys, setSelectedRowKeys } = useListSelection(records, selectionScope);
  const refresh = async () => {
    await Promise.all([query.refetch(), treeQuery.refetch()]);
  };
  const enabledMutation = useEnabledMutation(appApi.setEnabled, async () => {
    setSelectedRowKeys([]);
    await refreshAppQueries(client, appEnabledKeys);
  });

  const handleTreeSelect = (keys: React.Key[]) => {
    const domainId = keys.length === 0 || keys[0] === 'root' ? undefined : String(keys[0]);
    if (domainId === selectedDomainId) return;
    setSelectedDomainId(domainId);
    resetPage();
  };

  const handleOpenEdit = (id: string) => {
    openBillTab(props.appNumber, APP_EDIT_KEY, id, OperationType.EDIT);
  };

  const handleOpenAdd = () => {
    openAddNewTab(props.appNumber, APP_EDIT_KEY);
  };

  const columns: ColumnsType<AppListVO> = [
    {
      ellipsis: true,
      title: '编码',
      dataIndex: 'number',
      width: 150,
      render: (text, record) =>
        canView ? (
          <Button type="link" size="small" onClick={() => handleOpenEdit(record.id)}>
            {text}
          </Button>
        ) : (
          text
        ),
    },
    { ellipsis: true, title: '名称', dataIndex: 'name', width: 200 },
    { ellipsis: true, title: '所属领域', dataIndex: 'domainName', width: 120 },
    { ellipsis: true, title: '排序', dataIndex: 'seq', width: 80 },
    {
      ellipsis: true,
      title: '状态',
      dataIndex: 'enabled',
      width: 80,
      render: (value) => (value ? <Tag color="green">启用</Tag> : <Tag color="default">停用</Tag>),
    },
    { title: '描述', dataIndex: 'description', ellipsis: true },
    { ellipsis: true, title: '创建时间', dataIndex: 'createTime', width: 180 },
  ];

  const treePanel = (
    <ListTreePanel>
      <ListTree
        virtual={false}
        treeData={treeData}
        showLine={false}
        blockNode
        defaultExpandedKeys={['root']}
        selectedKeys={[selectedDomainId ?? 'root']}
        onSelect={handleTreeSelect}
      />
    </ListTreePanel>
  );

  return (
    <ListPage<AppListVO>
      {...props}
      title="应用"
      access={appAccess}
      loading={treeQuery.isLoading || query.isLoading}
      error={getBlockingQueryError(treeQuery) ?? getBlockingQueryError(query)}
      onRetry={refresh}
      total={total}
      pageNum={pageNum}
      pageSize={pageSize}
      quickSearchPlaceholder="搜索编码/名称"
      filterSummary={keyword ? `关键字：${keyword}` : undefined}
      treePanel={treePanel}
      onAddNew={handleOpenAdd}
      onEnable={() => enabledMutation.mutate({ ids: selectedRowKeys.map(String), enabled: true })}
      onDisable={() => enabledMutation.mutate({ ids: selectedRowKeys.map(String), enabled: false })}
      enabledCommandLoading={enabledMutation.isPending}
      onRefresh={refresh}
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
      onSelectChange={(keys) => setSelectedRowKeys(keys)}
    />
  );
};

export default AppListPage;
