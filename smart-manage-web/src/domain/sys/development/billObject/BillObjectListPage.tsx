import { useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Button } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { createAccessDeniedError } from '@/domain/common/page/access/access';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import ListPage from '@/domain/common/page/list/ListPage';
import ListTree from '@/domain/common/page/list/ListTree';
import ListTreePanel from '@/domain/common/page/list/ListTreePanel';
import type { ListColumnFeatures, ListFilterCondition } from '@/domain/common/page/list/listQuery';
import type { PageComponentProps } from '@/domain/common/page/types';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import { objectKindLabels } from '../billRuntime/masterLabels';
import { billObjectApi } from './api';
import BillObjectDetailModal from './BillObjectDetailModal';
import { directory, scopeKeys } from './directory';
import { billObjectAccess } from './permissions';
import { billObjectKeys } from './queryKeys';
import { describeOperations, sourceLabels, type BillObjectSummary } from './types';

const permissions = billObjectAccess.permissions;
const columnFeatures: ListColumnFeatures = {
  objectKind: {
    label: '对象类型',
    filter: {
      type: 'enum',
      options: Object.entries(objectKindLabels).map(([value, label]) => ({ value, label })),
    },
  },
  definitionSource: {
    label: '定义来源',
    filter: {
      type: 'enum',
      options: Object.entries(sourceLabels).map(([value, label]) => ({ value, label })),
    },
  },
};

export default function BillObjectListPage(props: PageComponentProps) {
  const administrator = useUserStore(selectIsAdministrator);
  const access = usePermissionAccess(administrator ? billObjectAccess.prefix : undefined);
  const canList = administrator && access.can(permissions.list);
  const canRead = canList && access.can(permissions.detail);
  const query = useQuery({
    queryKey: billObjectKeys.lists(),
    queryFn: ({ signal }) => billObjectApi.list(signal),
    enabled: canList,
    meta: { errorPresentation: 'local-initial' },
  });
  const [scope, setScope] = useState('all');
  const [keyword, setKeyword] = useState('');
  const [filters, setFilters] = useState<ListFilterCondition[]>([]);
  const [pageNum, setPageNum] = useState(1);
  const [pageSize, setPageSize] = useState(20);
  const [selected, setSelected] = useState<string>();
  const error =
    access.error ??
    (!access.loading && !canList ? createAccessDeniedError('无权访问业务对象目录') : null) ??
    getBlockingQueryError(query);
  // 树和列表消费同一份对象摘要。权限被撤回时同步移除已缓存的详情入口和内容。
  const records = useMemo(
    () => (canList && !error ? (query.data ?? []) : []),
    [canList, error, query.data],
  );
  const { treeData, scopes } = useMemo(() => directory(records), [records]);
  const rows = useMemo(() => {
    const kinds = filters.find((item) => item.field === 'objectKind')?.values;
    const sources = filters.find((item) => item.field === 'definitionSource')?.values;
    const search = keyword.toLowerCase();
    return records.filter(
      (row) =>
        (scope === 'all' || scopeKeys(row).includes(scope)) &&
        (!kinds?.length || kinds.includes(row.objectKind ?? 'BILL')) &&
        (!sources?.length || sources.includes(row.definitionSource)) &&
        (row.name.toLowerCase().includes(search) || row.objectKey.toLowerCase().includes(search)),
    );
  }, [scope, keyword, filters, records]);
  const lastPage = Math.max(1, Math.ceil(rows.length / pageSize));
  if (canList && query.isSuccess && !scopes.has(scope)) {
    setScope('all');
    setPageNum(1);
  } else if (canList && query.isSuccess && pageNum > lastPage) setPageNum(lastPage);
  const current =
    selected && canRead ? records.find((row) => row.objectKey === selected) : undefined;
  if (selected && !current) setSelected(undefined);

  const columns: ColumnsType<BillObjectSummary> = [
    {
      title: '对象键',
      dataIndex: 'objectKey',
      ellipsis: true,
      width: 245,
      render: (value: string) =>
        canRead ? (
          <Button type="link" size="small" title={value} onClick={() => setSelected(value)}>
            {value}
          </Button>
        ) : (
          value
        ),
    },
    { title: '对象名称', dataIndex: 'name', width: 160, ellipsis: true },
    {
      title: '对象类型',
      dataIndex: 'objectKind',
      width: 110,
      ellipsis: true,
      render: (_value, row) => objectKindLabels[row.objectKind ?? 'BILL'],
    },
    { title: '所属领域', dataIndex: 'domainName', width: 120, ellipsis: true },
    { title: '所属应用', dataIndex: 'appName', width: 120, ellipsis: true },
    {
      title: '定义来源',
      dataIndex: 'definitionSource',
      width: 112,
      ellipsis: true,
      render: (value: BillObjectSummary['definitionSource']) => sourceLabels[value],
    },
    {
      title: '定义版本',
      dataIndex: 'version',
      width: 90,
      ellipsis: true,
      render: (version: number) => 'V' + version,
    },
    { title: '支持的操作', dataIndex: 'operations', ellipsis: true, render: describeOperations },
  ];

  return (
    <>
      <ListPage<BillObjectSummary>
        {...props}
        title="业务对象目录"
        loading={access.loading || isInitialQueryPending(query)}
        error={error}
        onRetry={
          canList ? () => query.refetch() : administrator ? () => access.refetch() : undefined
        }
        onRefresh={canList ? () => query.refetch() : undefined}
        treePanel={
          <ListTreePanel>
            <ListTree
              virtual={false}
              showLine={false}
              blockNode
              treeData={treeData}
              defaultExpandedKeys={['all']}
              selectedKeys={[scope]}
              onSelect={(keys) => {
                setScope(String(keys[0] ?? 'all'));
                setPageNum(1);
              }}
            />
          </ListTreePanel>
        }
        rowKey="objectKey"
        columns={columns}
        columnFeatures={columnFeatures}
        columnFilters={filters}
        onColumnFiltersChange={(next) => {
          setFilters(next);
          setPageNum(1);
        }}
        onQuickSearch={(text) => {
          setKeyword(text.trim());
          setPageNum(1);
        }}
        quickSearchPlaceholder="搜索对象名称或对象键"
        filterSummary={keyword ? '关键字：' + keyword : undefined}
        dataSource={rows.slice((pageNum - 1) * pageSize, pageNum * pageSize)}
        total={rows.length}
        pageNum={pageNum}
        pageSize={pageSize}
        onPageChange={(page, size) => {
          setPageNum(page);
          setPageSize(size);
        }}
      />
      {current && (
        <BillObjectDetailModal
          key={current.objectKey}
          object={current}
          onClose={() => setSelected(undefined)}
        />
      )}
    </>
  );
}
