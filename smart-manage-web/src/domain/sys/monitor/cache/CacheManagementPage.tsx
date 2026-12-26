import { useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import type { ColumnsType } from 'antd/es/table';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import ListPage from '@/domain/common/page/list/ListPage';
import ListTree from '@/domain/common/page/list/ListTree';
import ListTreePanel from '@/domain/common/page/list/ListTreePanel';
import type { PageComponentProps } from '@/domain/common/page/types';
import { cacheApi } from './api';
import CacheEntryList from './CacheEntryList';
import { cacheAccess } from './permissions';
import { cacheQueryKeys } from './queryKeys';
import { scopeNodeKey, scopeNodeKeyFromFilter, toTreeNode } from './scopeTree';
import type { CacheScope } from './types';

const lookupLabels = {
  USER_ID: '用户 ID',
  CATEGORY_NUMBER: '分类编码',
  FIXED: '固定快照',
  INDEX: '实例索引',
  CATEGORY_ONLY: '仅登记',
};

interface CatalogRow {
  id: string;
  group: string;
  scope: CacheScope;
}

export default function CacheManagementPage(props: PageComponentProps) {
  // 工作台复用单例页签。只有从状态页重新定位时才重置旧范围和选中项。
  return <CacheDirectory key={props.context?.revision} {...props} />;
}

function CacheDirectory({ appNumber, context }: PageComponentProps) {
  const { can } = usePermissionAccess(cacheAccess.prefix);
  const queryClient = useQueryClient();
  const tree = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: cacheQueryKeys.scopeTree(),
    queryFn: cacheApi.scopeTree,
  });
  const [selected, setSelected] = useState(() =>
    context?.resourceKey
      ? scopeNodeKeyFromFilter({ scopeType: 'CACHE', resourceKey: context.resourceKey })
      : 'all',
  );
  const [browse, setBrowse] = useState(false);
  const select = (key: string) => {
    if (key === selected && key !== 'all') return;
    setSelected(key);
    setBrowse(false);
  };
  const groups = tree.data ?? [];
  const rows = groups.flatMap((group) =>
    group.children.map((scope) => ({ id: scopeNodeKey(scope), group: group.name, scope })),
  );
  const group = groups.find((item) => scopeNodeKey(item) === selected);
  const leaf = rows.find((row) => row.id === selected)?.scope;
  const current = group ?? leaf;
  // 目录变更后旧页签传来的定位可能不再有效。仅恢复目录，不把旧查询扩大到全部条目。
  if (tree.isSuccess && selected !== 'all' && !current) {
    setSelected('all');
    setBrowse(false);
  }
  const categoryOnly = leaf?.lookupType === 'CATEGORY_ONLY';
  const refreshTree = async () => {
    await queryClient.cancelQueries({ queryKey: cacheQueryKeys.scopeTree() });
    await tree.refetch();
  };
  const treePanel = (
    <ListTreePanel>
      <ListTree
        virtual={false}
        showLine={false}
        blockNode
        treeData={[{ key: 'all', title: '缓存目录', children: groups.map(toTreeNode) }]}
        defaultExpandAll
        selectedKeys={[current ? selected : 'all']}
        onSelect={(_, info) => select(String(info.node.key))}
      />
    </ListTreePanel>
  );
  const error = getBlockingQueryError(tree);
  // 只有显式浏览或点选可查询的叶节点才挂载条目查询，目录首屏不发起扫描或计数。
  if (
    !error &&
    ((leaf?.lookupType && !categoryOnly) || (browse && (group || selected === 'all')))
  ) {
    return (
      <CacheEntryList
        key={selected + (browse ? '-browse' : '-lookup')}
        appNumber={appNumber}
        treePanel={treePanel}
        scope={current}
        browse={browse}
        onBrowseChange={setBrowse}
        refreshTree={refreshTree}
      />
    );
  }

  const columns: ColumnsType<CatalogRow> = [
    {
      title: '缓存名称',
      dataIndex: 'id',
      width: 116,
      ellipsis: true,
      render: (_, row) =>
        row.scope.lookupType === 'CATEGORY_ONLY' ? (
          row.scope.name
        ) : (
          <button type="button" className="sm-table-link" onClick={() => select(row.id)}>
            {row.scope.name}
          </button>
        ),
    },
    { title: '所属范围', dataIndex: 'group', width: 98, ellipsis: true },
    {
      title: '用途',
      key: 'description',
      ellipsis: true,
      render: (_, row) => row.scope.description ?? '-',
    },
    {
      title: '查询方式',
      key: 'lookupType',
      width: 84,
      ellipsis: true,
      render: (_, row) => (row.scope.lookupType ? lookupLabels[row.scope.lookupType] : '-'),
    },
    {
      title: '默认有效期',
      key: 'expireSeconds',
      width: 96,
      ellipsis: true,
      render: (_, { scope }) => {
        if (scope.expireSeconds === undefined || scope.expireSeconds === null) return '-';
        return scope.expireSeconds % 60 === 0
          ? `${scope.expireSeconds / 60} 分钟`
          : `${scope.expireSeconds} 秒`;
      },
    },
    {
      title: '值预览',
      key: 'valueReadable',
      ellipsis: true,
      width: 76,
      render: (_, row) => {
        if (!row.scope.valueReadable) return '受限';
        return can(cacheAccess.permissions.value) ? '可查看' : '无权限';
      },
    },
  ];
  const visibleRows = rows.filter(
    (row) => !current || row.scope === leaf || group?.children.includes(row.scope),
  );
  return (
    <ListPage<CatalogRow>
      title="缓存管理"
      access={cacheAccess}
      treePanel={treePanel}
      loading={tree.isLoading}
      error={error}
      onRetry={refreshTree}
      onRefresh={refreshTree}
      filterSummary={current?.name}
      total={visibleRows.length}
      showPagination={false}
      tableNotice={
        categoryOnly
          ? {
              key: selected,
              title: '该类别包含敏感数据，仅展示用途，不查询具体条目。',
            }
          : undefined
      }
      toolbarActions={[
        { builtin: 'refresh' },
        ...(!leaf && tree.data && (group || selected === 'all')
          ? [
              {
                key: 'browse',
                label: group ? '浏览范围内条目' : '浏览全部条目',
                type: 'primary' as const,
                onClick: () => setBrowse(true),
              },
            ]
          : []),
      ]}
      rowKey="id"
      columns={columns}
      dataSource={visibleRows}
    />
  );
}
