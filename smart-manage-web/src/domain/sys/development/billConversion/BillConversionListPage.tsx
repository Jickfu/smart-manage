import { useMemo, useState } from 'react';
import { Button, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import ListPage from '@/domain/common/page/list/ListPage';
import ListTree from '@/domain/common/page/list/ListTree';
import ListTreePanel from '@/domain/common/page/list/ListTreePanel';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { OperationType, type PageComponentProps } from '@/domain/common/page/types';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { useWorkbenchStore } from '@/stores/workbench';
import { billConversionApi } from './api';
import { billConversionAccess } from './permissions';
import { billConversionKeys } from './queryKeys';
import { dependencyState, routeTree } from './routes';
import type { Route, RulePage, RuleSummary } from './types';
import { useConversionDirectory } from './useConversionDirectory';

const editKey = componentKeys.billConversionEdit;

export default function BillConversionListPage(props: PageComponentProps) {
  const directory = useConversionDirectory('list');
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const openAddNewTab = useWorkbenchStore((state) => state.openAddNewTab);
  const [scope, setScope] = useState('all');
  const [routes, setRoutes] = useState<Route[]>([]);
  const objects = useMemo(
    () => new Map(directory.objects.map((item) => [item.objectKey, item])),
    [directory.objects],
  );
  const { treeData, scopes } = useMemo(() => routeTree(routes, objects), [routes, objects]);
  const criteria = scopes.get(scope);
  const page = useListPageQuery<RuleSummary>({
    queryKey: [...billConversionKeys.lists(), criteria],
    queryFn: ({ pageNum, pageSize, keyword }) =>
      billConversionApi.listPage({ pageNum, pageSize, keyword, ...criteria }),
    enabled: directory.allowed && !!criteria,
  });
  // 每页同时返回完整路线。等待下一页时保留已展开的树，列表只显示当前筛选的记录。
  const data = page.query.data as RulePage | undefined;
  if (directory.allowed && !directory.loading && !criteria) {
    setScope('all');
    page.resetPage();
  }
  if (directory.allowed && page.query.isSuccess && data && data.routes !== routes)
    setRoutes(data.routes);
  const canView = directory.allowed && directory.can(billConversionAccess.permissions.detail);
  const error = directory.error ?? getBlockingQueryError(page.query);
  const columns: ColumnsType<RuleSummary> = [
    {
      title: '规则编码',
      dataIndex: 'number',
      ellipsis: true,
      width: 180,
      render: (number: string, row) =>
        canView ? (
          <Button
            type="link"
            size="small"
            title={number}
            onClick={() => openBillTab(props.appNumber, editKey, row.id, OperationType.EDIT)}
          >
            {number}
          </Button>
        ) : (
          number
        ),
    },
    { title: '规则名称', dataIndex: 'name', ellipsis: true, width: 200 },
    {
      title: '源单据',
      dataIndex: 'sourceKey',
      ellipsis: true,
      width: 160,
      render: (key: string) => objects.get(key)?.name ?? key,
    },
    {
      title: '目标单据',
      dataIndex: 'targetKey',
      ellipsis: true,
      width: 160,
      render: (key: string) => objects.get(key)?.name ?? key,
    },
    {
      title: '发布版本',
      dataIndex: 'publishedVersion',
      ellipsis: true,
      width: 100,
      render: (version: number) => (version ? 'V' + version : '未发布'),
    },
    {
      title: '草稿状态',
      dataIndex: 'changed',
      ellipsis: true,
      width: 120,
      render: (changed: boolean, row) =>
        !row.publishedVersion ? (
          '新建草稿'
        ) : changed ? (
          <Tag color="processing">有修改</Tag>
        ) : (
          '与发布版一致'
        ),
    },
    {
      title: '依赖状态',
      key: 'dependencies',
      ellipsis: true,
      width: 110,
      render: (_value, row) => {
        const state = dependencyState(row, objects);
        return state === '正常' ? (
          state
        ) : (
          <Tag color={state === '待重绑' ? 'warning' : 'error'}>{state}</Tag>
        );
      },
    },
  ];
  function refresh() {
    directory.refresh();
    page.onRefresh();
  }
  return (
    <ListPage<RuleSummary>
      {...props}
      access={billConversionAccess}
      title="单据转换"
      loading={directory.loading || isInitialQueryPending(page.query)}
      error={error}
      onRetry={refresh}
      onRefresh={directory.allowed ? refresh : undefined}
      onAddNew={directory.allowed ? () => openAddNewTab(props.appNumber, editKey) : undefined}
      treePanel={
        directory.allowed &&
        !error && (
          <ListTreePanel>
            <ListTree
              virtual={false}
              blockNode
              treeData={treeData}
              defaultExpandedKeys={['all']}
              selectedKeys={[scope]}
              onSelect={(keys) => {
                setScope(String(keys[0] ?? 'all'));
                page.resetPage();
              }}
            />
          </ListTreePanel>
        )
      }
      rowKey="id"
      columns={columns}
      dataSource={directory.allowed && !error ? page.records : []}
      total={page.total}
      pageNum={page.pageNum}
      pageSize={page.pageSize}
      onPageChange={page.onPageChange}
      onQuickSearch={page.onSearch}
      quickSearchPlaceholder="搜索规则编码或名称"
      filterSummary={page.keyword ? '关键字：' + page.keyword : undefined}
    />
  );
}
