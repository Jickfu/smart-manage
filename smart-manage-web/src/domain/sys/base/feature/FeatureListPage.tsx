import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useMemo, useState } from 'react';
import { Button, Tag } from 'antd';
import type { DataNode } from 'antd/es/tree';
import type { ColumnsType } from 'antd/es/table';
import { useQuery } from '@tanstack/react-query';
import ListPage from '@/domain/common/page/list/ListPage';
import ListTree from '@/domain/common/page/list/ListTree';
import ListTreePanel from '@/domain/common/page/list/ListTreePanel';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import type { PageComponentProps } from '@/domain/common/page/types';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { featureApi } from './api';
import FeatureEditPage from './FeatureEditPage';
import { featureAccess } from './permissions';
import { featureQueryKeys } from './queryKeys';
import { featureSourceLabels, type FeatureVO } from './types';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';

const columnFeatures: ListColumnFeatures = {
  featureKey: { label: '功能键', filter: { type: 'string' }, sorter: true },
  name: { label: '名称', filter: { type: 'string' }, sorter: true },
  appName: { label: '所属应用', filter: { type: 'string' } },
  source: {
    label: '来源',
    filter: {
      type: 'enum',
      options: Object.entries(featureSourceLabels).map(([value, label]) => ({ value, label })),
    },
  },
  seq: { label: '排序', filter: { type: 'number' }, sorter: true },
  visible: {
    label: '目录状态',
    filter: {
      type: 'boolean',
      options: [
        { label: '可见', value: true },
        { label: '隐藏', value: false },
      ],
    },
  },
};

type Scope = { type: 'all' } | { type: 'domain'; id: string } | { type: 'app'; id: string };

const FeatureListPage = (props: PageComponentProps) => {
  const [scope, setScope] = useState<Scope>({ type: 'all' });
  const [editId, setEditId] = useState<string | null>(null);
  const { can } = usePermissionAccess(featureAccess.prefix);
  const canRead = can(featureAccess.permissions.detail);
  const treeQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: featureQueryKeys.catalog(),
    queryFn: featureApi.catalog,
  });
  const directory = treeQuery.data;
  const missingScope =
    treeQuery.isSuccess &&
    scope.type !== 'all' &&
    !directory?.some((row) => (scope.type === 'domain' ? row.domainId : row.appId) === scope.id);
  const scopeParams = {
    domainId: !missingScope && scope.type === 'domain' ? scope.id : undefined,
    appId: !missingScope && scope.type === 'app' ? scope.id : undefined,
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
    columnQueryProps,
  } = useListPageQuery({
    queryKey: featureQueryKeys.list(scopeParams),
    queryFn: (params) => featureApi.listPage({ ...params, ...scopeParams }),
  });
  if (missingScope) {
    setScope({ type: 'all' });
    resetPage();
  }
  const treeData = useMemo<DataNode[]>(() => {
    const domains = new Map<string, DataNode>();
    for (const row of directory ?? []) {
      let domain = domains.get(row.domainId);
      if (!domain) {
        domain = { key: 'domain:' + row.domainId, title: row.domainName, children: [] };
        domains.set(row.domainId, domain);
      }
      if (row.appId) {
        domain.children!.push({ key: 'app:' + row.appId, title: row.appName, isLeaf: true });
      }
    }
    return [{ key: 'all', title: '全部应用', children: [...domains.values()] }];
  }, [directory]);
  const columns: ColumnsType<FeatureVO> = [
    {
      ellipsis: true,
      title: '功能键',
      dataIndex: 'featureKey',
      width: 260,
      render: (value, record) =>
        canRead ? (
          <Button type="link" size="small" onClick={() => setEditId(record.id)}>
            {value}
          </Button>
        ) : (
          value
        ),
    },
    { ellipsis: true, title: '名称', dataIndex: 'name' },
    { ellipsis: true, title: '所属应用', dataIndex: 'appName', width: 140 },
    {
      ellipsis: true,
      title: '来源',
      dataIndex: 'source',
      width: 90,
      render: (value: FeatureVO['source']) => featureSourceLabels[value],
    },
    { ellipsis: true, title: '排序', dataIndex: 'seq', width: 70 },
    {
      ellipsis: true,
      title: '目录状态',
      dataIndex: 'visible',
      width: 90,
      render: (value) => (value ? <Tag color="green">可见</Tag> : <Tag>隐藏</Tag>),
    },
  ];
  return (
    <>
      <ListPage<FeatureVO>
        {...props}
        title="功能"
        access={featureAccess}
        loading={query.isLoading || treeQuery.isLoading}
        error={(getBlockingQueryError(query) ?? getBlockingQueryError(treeQuery)) as Error | null}
        onRetry={() => Promise.all([query.refetch(), treeQuery.refetch()])}
        total={total}
        pageNum={pageNum}
        pageSize={pageSize}
        quickSearchPlaceholder="搜索功能键/名称"
        filterSummary={keyword ? `关键字：${keyword}` : undefined}
        treePanel={
          <ListTreePanel>
            <ListTree
              virtual={false}
              blockNode
              treeData={treeData}
              defaultExpandedKeys={['all']}
              selectedKeys={[scope.type === 'all' ? 'all' : `${scope.type}:${scope.id}`]}
              onSelect={(keys) => {
                const key = String(keys[0] ?? 'all');
                resetPage();
                if (key.startsWith('domain:'))
                  setScope({ type: 'domain', id: key.slice('domain:'.length) });
                else if (key.startsWith('app:'))
                  setScope({ type: 'app', id: key.slice('app:'.length) });
                else setScope({ type: 'all' });
              }}
            />
          </ListTreePanel>
        }
        onRefresh={async () => {
          await Promise.all([onRefresh(), treeQuery.refetch()]);
        }}
        onQuickSearch={onSearch}
        onPageChange={onPageChange}
        rowKey="id"
        columns={columns}
        expandedFilterFields={['source', 'visible']}
        columnFeatures={columnFeatures}
        {...columnQueryProps}
        dataSource={records}
      />
      {canRead && (
        <FeatureEditPage
          appNumber={props.appNumber}
          open={Boolean(editId)}
          featureId={editId}
          onClose={() => setEditId(null)}
        />
      )}
    </>
  );
};

export default FeatureListPage;
