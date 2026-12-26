import { useState, type ReactNode } from 'react';
import { Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useQueryClient } from '@tanstack/react-query';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { getBatchLimitNotice } from '@/domain/common/page/command/batchLimit';
import type { PageAction } from '@/domain/common/page/command/pageActions';
import ListPage from '@/domain/common/page/list/ListPage';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { OperationType } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { cacheApi } from './api';
import { cacheAccess } from './permissions';
import { cacheQueryKeys } from './queryKeys';
import type { CacheEntry, CacheScope, CacheScopeFilter } from './types';
import { useCacheRemoval } from './useCacheRemoval';

interface CacheEntryListProps {
  appNumber: string;
  treePanel: ReactNode;
  scope?: CacheScope;
  browse: boolean;
  onBrowseChange: (browse: boolean) => void;
  refreshTree: () => Promise<void>;
}

export default function CacheEntryList({
  appNumber,
  treePanel,
  scope,
  browse,
  onBrowseChange,
  refreshTree,
}: CacheEntryListProps) {
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const { can } = usePermissionAccess(cacheAccess.prefix);
  const client = useQueryClient();
  const [logicalKey, setLogicalKey] = useState('');
  const lookup = scope?.lookupType;
  const byId = lookup === 'USER_ID';
  const variable = byId || lookup === 'CATEGORY_NUMBER';
  const exact = variable && !browse;
  const label = scope?.name ?? '全部缓存';
  const field = byId ? '用户 ID' : '分类编码';
  const valid = byId
    ? /^[0-9]{1,19}$/.test(logicalKey)
    : logicalKey.trim() !== '' && Array.from(logicalKey).length <= 64;
  // 只有显式提交的完整业务标识才允许精确查询。空值和非法输入均不能退回前缀遍历。
  const filter: CacheScopeFilter = {
    scopeType: scope?.type ?? 'ALL',
    resourceKey: scope?.resourceKey,
    ...(exact ? { logicalKey } : {}),
  };
  const list = useListPageQuery({
    queryKey: cacheQueryKeys.entries(filter),
    queryFn: (params) => cacheApi.listPage({ ...params, ...filter }),
    enabled: !exact || valid,
  });
  const selection = useListSelection(
    list.records.map((entry) => ({ ...entry, id: entry.identity })),
    list.selectionScope,
  );
  const removal = useCacheRemoval(selection.clearSelection);
  const batchNotice = getBatchLimitNotice(selection.selectedRecords.length, 100, '删除缓存');
  const refresh = async () => {
    // 没有数据的首次读取会被 refetch 复用，主动刷新时先取消在途旧请求。
    await client.cancelQueries({ queryKey: list.pageQueryKey, exact: true });
    list.onRefresh();
    await refreshTree();
  };
  const search = (value: string) => {
    if (!exact) {
      list.onSearch(value);
    } else if (value === logicalKey) {
      list.onRefresh();
    } else {
      setLogicalKey(value);
    }
  };
  const toolbar: PageAction<'refresh'>[] = [{ builtin: 'refresh' }];
  if (!scope?.resourceKey) {
    toolbar.push({
      key: 'directory',
      label: '返回目录',
      type: 'primary',
      onClick: () => onBrowseChange(false),
    });
  } else if (variable) {
    toolbar.push({
      key: 'browse',
      label: exact ? '浏览该类条目' : '精确查询',
      type: 'primary',
      onClick: () => onBrowseChange(!browse),
    });
  }
  const application = scope?.type !== 'INFRASTRUCTURE';
  if (application) {
    toolbar.push({
      key: 'delete',
      label: '删除所选',
      permission: cacheAccess.permissions.delete,
      danger: true,
      disabled: !selection.selectedRowKeys.length || Boolean(batchNotice),
      loading: removal.pending === 'delete',
      onClick: () => removal.deleteEntries(selection.selectedRecords, label),
    });
  }
  const cacheName = scope?.type === 'CACHE' ? scope.resourceKey : undefined;
  if (cacheName) {
    toolbar.push({
      key: 'clear',
      label: '清理该类缓存',
      permission: cacheAccess.permissions.clear,
      danger: true,
      loading: removal.pending === 'clear',
      onClick: () => removal.clearCategory(cacheName, label),
    });
  } else if (!scope) {
    toolbar.push({
      key: 'clearAll',
      label: '清空全部应用缓存',
      permission: cacheAccess.permissions.clearAll,
      danger: true,
      loading: removal.pending === 'clearAll',
      onClick: removal.clearAll,
    });
  }
  const columns: ColumnsType<CacheEntry> = [
    {
      title: 'Key',
      dataIndex: 'key',
      ellipsis: true,
      render: (key, record) => {
        if (!record.valueReadable || !can(cacheAccess.permissions.value)) return key;
        return (
          <button
            type="button"
            className="sm-table-link"
            onClick={() =>
              openBillTab(appNumber, 'sys/monitor/cache-value', record.identity, OperationType.VIEW)
            }
          >
            {key}
          </button>
        );
      },
    },
    { ellipsis: true, title: '缓存', dataIndex: 'cacheDisplayName', width: 116 },
    {
      ellipsis: true,
      title: '存储位置',
      dataIndex: 'storage',
      width: 96,
      render: (value) => <Tag color={value === 'LOCAL' ? 'blue' : 'purple'}>{value}</Tag>,
    },
    { ellipsis: true, title: '类型', dataIndex: 'type', width: 88 },
    {
      ellipsis: true,
      title: 'TTL',
      dataIndex: 'ttl',
      width: 100,
      render: (value: CacheEntry['ttl']) => {
        if (value === undefined || value === null) return '-';
        // 服务端 Long 以字符串传输，TTL 的负数是 Redis 约定的特殊状态。
        if (value === '-1') return '永久';
        if (value === '-2') return '不存在';
        return `${value} 秒`;
      },
    },
    {
      ellipsis: true,
      title: '内存',
      dataIndex: 'memoryBytes',
      width: 96,
      render: (value: CacheEntry['memoryBytes']) =>
        value === undefined || value === null ? '-' : `${value} B`,
    },
    {
      ellipsis: true,
      title: '值预览',
      dataIndex: 'valueReadable',
      width: 88,
      render: (value) => {
        if (!value) return <Tag color="warning">敏感</Tag>;
        return can(cacheAccess.permissions.value) ? '可查看' : '无权限';
      },
    },
  ];
  const formatHint = byId ? '用户 ID 为 1 至 19 位数字' : '分类编码最多 64 个字符，区分大小写';
  const searchEnabled = lookup !== 'FIXED';
  return (
    <ListPage<CacheEntry>
      title="缓存管理"
      access={cacheAccess}
      loading={list.query.isLoading}
      error={getBlockingQueryError(list.query)}
      onRetry={refresh}
      total={list.total}
      pageNum={list.pageNum}
      pageSize={list.pageSize}
      showPagination={!exact && lookup !== 'FIXED'}
      quickSearchPlaceholder={exact ? `输入${field}` : '搜索 Key 或缓存名称'}
      filterSummary={exact && valid ? `${label} · ${field} ${logicalKey}` : label}
      tableNotice={
        exact && !valid
          ? {
              key: 'lookup',
              title: `${formatHint}。输入完整标识后按回车查询。`,
              type: logicalKey ? 'warning' : 'info',
            }
          : batchNotice
      }
      treePanel={treePanel}
      toolbarActions={toolbar}
      onRefresh={refresh}
      onQuickSearch={searchEnabled ? search : undefined}
      onPageChange={list.onPageChange}
      rowKey="identity"
      columns={columns}
      dataSource={list.records}
      selectMode={application && can(cacheAccess.permissions.delete) ? 'checkbox' : undefined}
      selectedRowKeys={selection.selectedRowKeys}
      onSelectChange={selection.setSelectedRowKeys}
      isRowSelectable={(record) => Boolean(record.cacheName) && can(cacheAccess.permissions.delete)}
    />
  );
}
