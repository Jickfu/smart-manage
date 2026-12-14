import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useMemo, useState } from 'react';
import { Button, Tag } from 'antd';
import type { DataNode } from 'antd/es/tree';
import type { ColumnsType } from 'antd/es/table';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import ListPage from '@/domain/common/page/list/ListPage';
import ListTree from '@/domain/common/page/list/ListTree';
import ListTreePanel from '@/domain/common/page/list/ListTreePanel';
import { getBatchLimitNotice } from '@/domain/common/page/command/batchLimit';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { OperationType } from '@/domain/common/page/types';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { useWorkbenchStore } from '@/stores/workbench';
import { cacheApi } from './api';
import { cacheAccess } from './permissions';
import { cacheQueryKeys } from './queryKeys';
import { scopeNodeKey, scopeNodeKeyFromFilter, toTreeNode } from './scopeTree';
import type { CacheEntry, CacheEntryKey, CacheScopeFilter } from './types';

function entryKey(entry: CacheEntry): CacheEntryKey {
  return { storage: entry.storage, cacheName: entry.cacheName, key: entry.key };
}

const CACHE_VALUE_COMPONENT = 'sys/monitor/cache-value';
const ALL_SCOPE: CacheScopeFilter = { scopeType: 'ALL' };

export default function CacheManagementPage(props: PageComponentProps) {
  const confirmOperation = useOperationConfirm();
  const feedback = useOperationFeedback();
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const { can } = usePermissionAccess(cacheAccess.prefix);
  const queryClient = useQueryClient();
  const [scope, setScope] = useState<CacheScopeFilter>(ALL_SCOPE);
  const [scopeLabel, setScopeLabel] = useState('全部缓存');
  const scopeTreeQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: cacheQueryKeys.scopeTree(),
    queryFn: cacheApi.scopeTree,
  });
  const scopeError = getBlockingQueryError(scopeTreeQuery);
  const list = useListPageQuery({
    queryKey: cacheQueryKeys.entries(scope),
    queryFn: (params) => cacheApi.listPage({ ...params, ...scope }),
  });
  const {
    selectedRowKeys,
    setSelectedRowKeys,
    selectedRecords: selectedEntries,
  } = useListSelection(
    list.records.map((entry) => ({ ...entry, id: entry.identity })),
    { ...list.selectionScope, blocked: list.selectionScope.blocked || Boolean(scopeError) },
  );
  const treeData = useMemo<DataNode[]>(() => {
    return [
      {
        key: 'all',
        title: '全部缓存',
        children: (scopeTreeQuery.data ?? []).map(toTreeNode),
      },
    ];
  }, [scopeTreeQuery.data]);
  const batchLimitNotice = getBatchLimitNotice(selectedEntries.length, 100, '删除缓存');
  const deleteMutation = useCommandMutation({
    mutationFn: cacheApi.delete,
    onSuccess: async (deletedCount) => {
      // 跨页选择后部分缓存可能已过期，以服务端的实际删除数为准。
      feedback.success(`已删除 ${deletedCount} 个缓存条目`);
      setSelectedRowKeys([]);
      await queryClient.invalidateQueries({ queryKey: cacheQueryKeys.all });
    },
  });
  const clearAllMutation = useCommandMutation({
    mutationFn: cacheApi.clearAll,
    successMessage: '全部已登记应用缓存已清理',
    onSuccess: () => queryClient.invalidateQueries({ queryKey: cacheQueryKeys.all }),
  });
  const categoryOnly =
    scope.scopeType === 'INFRASTRUCTURE' &&
    scope.resourceKey != null &&
    scope.resourceKey !== 'monitor-instances';
  const confirmDelete = (entries: CacheEntry[]) =>
    void confirmOperation({
      type: 'delete',
      title: `删除 ${entries.length} 个缓存条目？`,
      description: `范围：${JSON.stringify(scopeLabel)}。\n删除后无法恢复，请确认这些缓存可以安全重建。`,
      confirmText: '确认删除',
      onConfirm: () => deleteMutation.mutateAsync(entries.map(entryKey)),
    });
  const columns: ColumnsType<CacheEntry> = [
    {
      title: 'Key',
      dataIndex: 'key',
      ellipsis: true,
      render: (key, record) => {
        if (!record.valueReadable || !can(cacheAccess.permissions.value)) {
          return <span>{key}</span>;
        }
        return (
          <Button
            type="link"
            size="small"
            onClick={() =>
              openBillTab(
                props.appNumber,
                CACHE_VALUE_COMPONENT,
                record.identity,
                OperationType.VIEW,
              )
            }
          >
            {key}
          </Button>
        );
      },
    },
    { ellipsis: true, title: '缓存', dataIndex: 'cacheDisplayName', width: 140 },
    {
      ellipsis: true,
      title: '存储位置',
      dataIndex: 'storage',
      width: 110,
      render: (value) => <Tag color={value === 'LOCAL' ? 'blue' : 'purple'}>{value}</Tag>,
    },
    { ellipsis: true, title: '类型', dataIndex: 'type', width: 100 },
    {
      ellipsis: true,
      title: 'TTL',
      dataIndex: 'ttl',
      width: 110,
      render: (value) =>
        value == null ? '-' : value === -1 ? '永久' : value === -2 ? '不存在' : `${value} 秒`,
    },
    {
      ellipsis: true,
      title: '内存',
      dataIndex: 'memoryBytes',
      width: 110,
      render: (value) => (value == null ? '-' : `${value} B`),
    },
    {
      ellipsis: true,
      title: 'Value',
      dataIndex: 'valueReadable',
      width: 100,
      render: (value) => (value ? '可查看' : <Tag color="warning">敏感</Tag>),
    },
  ];
  return (
    <>
      <ListPage<CacheEntry>
        title="缓存管理"
        access={cacheAccess}
        loading={list.query.isLoading}
        error={scopeError ?? getBlockingQueryError(list.query)}
        onRetry={() => {
          void scopeTreeQuery.refetch();
          list.onRefresh();
        }}
        total={list.total}
        pageNum={list.pageNum}
        pageSize={list.pageSize}
        quickSearchPlaceholder="搜索 Key 或缓存名称"
        filterSummary={scope.scopeType === 'ALL' ? undefined : scopeLabel}
        tableNotice={
          categoryOnly
            ? {
                key: `cache-category-${scopeLabel}`,
                title: '该类别包含安全敏感数据，仅登记 Key 规则，不扫描或展示具体条目。',
              }
            : batchLimitNotice
        }
        treePanel={
          <ListTreePanel>
            <ListTree
              virtual={false}
              showLine={false}
              blockNode
              treeData={treeData}
              defaultExpandedKeys={['all', ...(scopeTreeQuery.data ?? []).map(scopeNodeKey)]}
              selectedKeys={[scopeNodeKeyFromFilter(scope)]}
              onSelect={(_, info) => {
                const selectedKey = String(info.node.key);
                if (selectedKey.startsWith('cache:')) {
                  setScope({ scopeType: 'CACHE', resourceKey: selectedKey.slice('cache:'.length) });
                } else if (selectedKey.startsWith('infrastructure:')) {
                  setScope({
                    scopeType: 'INFRASTRUCTURE',
                    resourceKey: selectedKey.slice('infrastructure:'.length),
                  });
                } else if (selectedKey === 'application') {
                  setScope({ scopeType: 'APPLICATION' });
                } else if (selectedKey === 'infrastructure') {
                  setScope({ scopeType: 'INFRASTRUCTURE' });
                } else {
                  setScope(ALL_SCOPE);
                }
                setScopeLabel(String(info.node.title ?? '全部缓存'));
                list.resetPage();
                setSelectedRowKeys([]);
              }}
            />
          </ListTreePanel>
        }
        toolbarActions={[
          { builtin: 'refresh' },
          {
            key: 'delete',
            label: '删除所选',
            permission: cacheAccess.permissions.delete,
            danger: true,
            disabled: selectedRowKeys.length === 0 || Boolean(batchLimitNotice),
            loading: deleteMutation.isPending,
            onClick: () => confirmDelete(selectedEntries),
          },
          {
            key: 'clearAll',
            label: '清空全部应用缓存',
            permission: cacheAccess.permissions.clearAll,
            danger: true,
            loading: clearAllMutation.isPending,
            onClick: () =>
              void confirmOperation({
                type: 'destructive',
                title: '清空全部已登记应用缓存？',
                description: '包含当前节点本地缓存和共享 Redis 应用缓存；不会执行 FLUSHDB。',
                confirmText: '确认清空',
                onConfirm: () => clearAllMutation.mutateAsync(),
              }),
          },
        ]}
        onRefresh={list.onRefresh}
        onQuickSearch={list.onSearch}
        onPageChange={list.onPageChange}
        rowKey="identity"
        columns={columns}
        dataSource={list.records}
        selectMode="checkbox"
        selectedRowKeys={selectedRowKeys}
        onSelectChange={setSelectedRowKeys}
        isRowSelectable={(record) => Boolean(record.cacheName)}
      />
    </>
  );
}
