import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { formatOperationTargets } from '@/domain/common/component/formatOperationTargets';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useCallback, useMemo, useState } from 'react';
import { Button } from 'antd';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import type { ColumnsType } from 'antd/es/table';
import { useQuery } from '@tanstack/react-query';
import ListPage from '@/domain/common/page/list/ListPage';
import ListFilterSummary from '@/domain/common/page/list/ListFilterSummary';
import ListTree from '@/domain/common/page/list/ListTree';
import ListTreePanel from '@/domain/common/page/list/ListTreePanel';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import type { PageComponentProps } from '@/domain/common/page/types';
import PermissionEditPage from './PermissionEditPage';
import PermissionUsageModal from './PermissionUsageModal';
import { permissionApi } from './api';
import {
  buildPermissionCatalog,
  hasPermissionScope,
  permissionScopeParams,
} from './permissionOwner';
import { permissionAccess } from './permissions';
import { permissionQueryKeys } from './queryKeys';
import type { PermissionListVO } from './types';
import { usePermissionDeleteMutation } from './usePermissionDeleteMutation';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';

const columnFeatures: ListColumnFeatures = {
  number: { label: '编码', filter: { type: 'string' }, sorter: true },
  name: { label: '名称', filter: { type: 'string' }, sorter: true },
  featureName: { label: '所属功能', filter: { type: 'string' } },
  appName: { label: '所属应用', filter: { type: 'string' } },
};

const PermissionListPage = (props: PageComponentProps) => {
  // 工作台复用列表页签。再次从功能详情定位时重置旧的搜索、分页和勾选。
  return <PermissionList key={props.context?.revision} {...props} />;
};

const PermissionList = (props: PageComponentProps) => {
  const confirmOperation = useOperationConfirm();
  const { can } = usePermissionAccess(permissionAccess.prefix);
  const [scope, setScope] = useState('all');
  const [featureId, setFeatureId] = useState(props.context?.featureId);
  const [usageId, setUsageId] = useState<string | null>(null);
  const catalogQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: permissionQueryKeys.catalog(),
    queryFn: permissionApi.catalog,
  });
  const treeData = useMemo(
    () => buildPermissionCatalog(catalogQuery.data ?? [], true),
    [catalogQuery.data],
  );
  // 目录刷新成功后才移除失效范围。查询和树共用有效范围，范围变化同时清空跨页勾选。
  const effectiveScope =
    catalogQuery.isSuccess && !hasPermissionScope(treeData, scope) ? 'all' : scope;
  // 隐藏功能也可能已有权限。显式定位独立于目录可见性，切换树节点即退出定位。
  const scopeParams = featureId ? { featureId } : permissionScopeParams(effectiveScope);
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
    selectionScope,
    columnQueryProps,
  } = useListPageQuery({
    queryKey: permissionQueryKeys.list(scopeParams),
    queryFn: (params) => permissionApi.listPage({ ...params, ...scopeParams }),
  });
  if (scope !== effectiveScope) {
    setScope(effectiveScope);
    resetPage();
  }
  const { selectedRowKeys, setSelectedRowKeys, selectedRecords, retainFailed } = useListSelection(
    records,
    selectionScope,
  );
  const [editId, setEditId] = useState<string | null>(null);
  const [modalOpen, setModalOpen] = useState(false);
  const deleteMutation = usePermissionDeleteMutation(retainFailed);
  const openEdit = useCallback((id: string | null) => {
    setEditId(id);
    setModalOpen(true);
  }, []);
  const columns: ColumnsType<PermissionListVO> = [
    {
      ellipsis: true,
      title: '编码',
      dataIndex: 'number',
      width: 240,
      render: (text, record) =>
        can(permissionAccess.permissions.detail) ? (
          <Button type="link" size="small" onClick={() => openEdit(record.id)}>
            {text}
          </Button>
        ) : (
          text
        ),
    },
    { ellipsis: true, title: '名称', dataIndex: 'name', minWidth: 180 },
    {
      ellipsis: true,
      title: '来源',
      dataIndex: 'source',
      width: 92,
      render: (source) => (source === 'SYSTEM' ? '系统内置' : '自定义'),
    },
    {
      ellipsis: true,
      title: '授权范围',
      dataIndex: 'administratorOnly',
      width: 108,
      render: (administratorOnly) => (administratorOnly ? '仅管理员' : '可分配角色'),
    },
    {
      ellipsis: true,
      title: '所属功能',
      dataIndex: 'featureName',
      width: 160,
      render: (value) => value ?? '应用级权限',
    },
    { ellipsis: true, title: '所属应用', dataIndex: 'appName', width: 160 },
  ];
  const handleDelete = () => {
    const commandIds = selectedRowKeys.map(String);
    const targets = selectedRecords.map((record) => `${record.number} — ${record.name}`);
    void confirmOperation({
      type: 'delete',
      title: '确认删除',
      description: `将删除以下权限，是否继续？\n${formatOperationTargets(targets)}`,
      confirmText: '删除',
      cancelText: '取消',
      onConfirm: () => deleteMutation.mutateAsync(commandIds),
    });
  };

  return (
    <>
      <ListPage<PermissionListVO>
        {...props}
        title="权限定义"
        access={permissionAccess}
        loading={query.isLoading || catalogQuery.isLoading}
        error={
          (getBlockingQueryError(query) ?? getBlockingQueryError(catalogQuery)) as Error | null
        }
        onRetry={() => Promise.all([query.refetch(), catalogQuery.refetch()])}
        total={total}
        pageNum={pageNum}
        pageSize={pageSize}
        quickSearchPlaceholder="搜索编码/名称"
        filterSummary={
          <>
            {featureId && (
              <ListFilterSummary
                items={[
                  {
                    key: 'feature',
                    label:
                      '所属功能：' +
                      (records[0]?.featureName || props.context?.featureName || featureId),
                    onRemove: () => {
                      setFeatureId(undefined);
                      resetPage();
                    },
                  },
                ]}
              />
            )}
            {keyword && `关键字：${keyword}`}
          </>
        }
        treePanel={
          <ListTreePanel>
            <ListTree
              virtual={false}
              blockNode
              treeData={treeData}
              defaultExpandedKeys={['all']}
              selectedKeys={featureId ? [] : [effectiveScope]}
              onSelect={(keys) => {
                setFeatureId(undefined);
                setSelectedRowKeys([]);
                resetPage();
                setScope(String(keys[0] ?? 'all'));
              }}
            />
          </ListTreePanel>
        }
        onAddNew={() => openEdit(null)}
        toolbarActions={[
          { builtin: 'add' },
          { builtin: 'refresh' },
          {
            key: 'usage',
            label: '查看引用',
            permission: permissionAccess.permissions.usage,
            disabled: selectedRecords.length !== 1,
            onClick: () => setUsageId(selectedRecords[0]?.id ?? null),
          },
          {
            key: 'deleteCustom',
            label: '删除',
            danger: true,
            permission: permissionAccess.permissions.delete,
            disabled:
              !selectedRecords.length ||
              selectedRecords.some((record) => record.source !== 'CUSTOM'),
            loading: deleteMutation.isPending,
            onClick: handleDelete,
          },
        ]}
        onRefresh={async () => {
          await Promise.all([onRefresh(), catalogQuery.refetch()]);
        }}
        onQuickSearch={onSearch}
        onPageChange={onPageChange}
        rowKey="id"
        columns={columns}
        columnFeatures={columnFeatures}
        {...columnQueryProps}
        dataSource={records}
        selectMode="checkbox"
        selectedRowKeys={selectedRowKeys}
        onSelectChange={setSelectedRowKeys}
      />
      <PermissionUsageModal
        open={usageId !== null}
        permissionId={usageId}
        onClose={() => setUsageId(null)}
      />
      <PermissionEditPage
        open={modalOpen}
        catalog={catalogQuery.data ?? []}
        permissionId={editId}
        onClose={() => setModalOpen(false)}
        onSaved={() => setModalOpen(false)}
      />
    </>
  );
};

export default PermissionListPage;
