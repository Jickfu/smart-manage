import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useEffect, useRef, useState } from 'react';
import { Button, Tag } from 'antd';
import type { DataNode } from 'antd/es/tree';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import type { ColumnsType } from 'antd/es/table';
import ListPage from '@/domain/common/page/list/ListPage';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { getBatchLimitNotice } from '@/domain/common/page/command/batchLimit';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import ListTree from '@/domain/common/page/list/ListTree';
import ListTreePanel from '@/domain/common/page/list/ListTreePanel';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { downloadBlob } from '@/domain/common/dataExchange/fileDownload';
import { openApiPlatformApi } from '../api';
import { openApiApplicationAccess, openApiCatalogAccess } from '../permissions';
import { openApiQueryKeys } from '../queryKeys';
import type { OpenApiPageData, OpenApiRelease, OpenApiReleaseSummary } from '../types';
import { buildCatalogTree, catalogFilterFromTreeKey } from './catalogHierarchy';
import { OpenApiRegistrationTag } from './OpenApiRegistrationTag';
import { OfflineImpact, OpenApiCatalogApplications } from './OpenApiCatalogApplications';
import { useInvocationNavigation } from '../invocation/useInvocationNavigation';
import '../OpenApiPage.css';

const statusLabels: Record<OpenApiRelease['status'], string> = {
  DRAFT: '草稿',
  PUBLISHED: '已发布',
  OFFLINE: '已下线',
};

const columnFeatures: ListColumnFeatures = {
  status: {
    label: '状态',
    filter: {
      type: 'enum',
      options: Object.entries(statusLabels).map(([value, label]) => ({ value, label })),
    },
  },
  apiVersion: { label: '版本', filter: { type: 'string', defaultOperator: 'EQ' } },
  path: { label: '路径', filter: { type: 'string' } },
};

const OpenApiCatalogPage = (props: PageComponentProps) => {
  const [treeKey, setTreeKey] = useState<string>();
  const [applicationsRelease, setApplicationsRelease] = useState<OpenApiReleaseSummary>();
  const [checkingImpact, setCheckingImpact] = useState(false);
  const impactTarget = useRef<OpenApiReleaseSummary | null>(null);
  const openInvocations = useInvocationNavigation(props.appNumber, props.active);
  const { can } = usePermissionAccess(openApiCatalogAccess.prefix);
  const canPublish = can(openApiCatalogAccess.permissions.publish);
  const canList = can(openApiCatalogAccess.permissions.listPage);
  const applicationPermissions = usePermissionAccess(
    !canPublish && canList ? openApiApplicationAccess.prefix : undefined,
  );
  const canViewApplications =
    canPublish ||
    (canList && applicationPermissions.can(openApiApplicationAccess.permissions.listPage));
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const queryClient = useQueryClient();
  const confirmOperation = useOperationConfirm();
  const feedback = useOperationFeedback();
  const hierarchyQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: openApiQueryKeys.catalogList({ hierarchy: true }),
    queryFn: openApiPlatformApi.catalogHierarchy,
  });
  const catalogTree = buildCatalogTree(hierarchyQuery.data ?? []);
  const effectiveTreeKey = hierarchyQuery.data?.some((node) => node.key === treeKey)
    ? treeKey
    : catalogTree[0]?.key;
  const hierarchyError = getBlockingQueryError(hierarchyQuery);
  const scopeReady = hierarchyQuery.data !== undefined && !hierarchyError;
  const list = useListPageQuery({
    enabled: scopeReady,
    queryKey: openApiQueryKeys.catalogList({ treeKey: effectiveTreeKey }),
    queryFn: (form) =>
      openApiPlatformApi.catalogList({
        ...form,
        ...catalogFilterFromTreeKey(effectiveTreeKey),
      }),
  });
  const {
    selectedRowKeys: selectedKeys,
    setSelectedRowKeys: setSelectedKeys,
    singleSelectedRecord: selected,
  } = useListSelection(list.records, {
    ...list.selectionScope,
    blocked: Boolean(hierarchyError) || list.selectionScope.blocked,
  });
  const batchLimitNotice = getBatchLimitNotice(selectedKeys.length, 100, '导出接入文档');
  useEffect(
    () => () => {
      // 离开页签、切换选中项或权限失效后，慢查询不能再弹出之前版本的下线确认。
      impactTarget.current = null;
    },
    [props.active, selected?.id, selected?.version, canPublish],
  );
  const refreshCatalog = async () => {
    if (!list.query.isEnabled) return;
    // 等待期间可能已经翻页或搜索，refetch 的返回值会跟随当前页面。只核对原页实际更新的结果。
    const before = queryClient.getQueryState(list.pageQueryKey);
    await list.query.refetch();
    const latest = queryClient.getQueryState<OpenApiPageData<OpenApiReleaseSummary>>(
      list.pageQueryKey,
    );
    if (
      !latest?.data ||
      latest.status !== 'success' ||
      latest.fetchStatus !== 'idle' ||
      latest.dataUpdateCount === before?.dataUpdateCount
    )
      return;
    // 其他工作台发布或下线后，记录也可能被当前状态筛选移出列表。只重读可能变更的详情。
    const releases = new Map(latest.data.records.map((release) => [release.id, release]));
    const ids = new Set([...releases.keys(), ...list.records.map(({ id }) => id)]);
    await Promise.all(
      [...ids].map((id) => {
        const queryKey = openApiQueryKeys.catalogDetail(id);
        const detail = queryClient.getQueryState<OpenApiRelease>(queryKey);
        const release = releases.get(id);
        const cached = detail?.data;
        // 部署代码变化不会改变数据库版本，仍需重读注册状态和试调能力。
        if (
          !detail ||
          (cached &&
            release &&
            (cached.version > release.version ||
              (cached.version === release.version &&
                cached.registrationStatus === release.registrationStatus &&
                cached.registrationReason === release.registrationReason &&
                cached.testable === release.testable)))
        )
          return;
        return queryClient.resetQueries({ queryKey });
      }),
    );
  };
  const statusMutation = useCommandMutation({
    mutationFn: (release: OpenApiReleaseSummary) =>
      openApiPlatformApi.catalogStatus({
        id: release.id,
        version: release.version,
        status: release.status === 'PUBLISHED' ? 'OFFLINE' : 'PUBLISHED',
      }),
    onSuccess: async (_result, release) => {
      setSelectedKeys([]);
      // 初次读取还没有缓存数据时，直接失效会复用状态切换前的请求。
      await Promise.all([
        queryClient.cancelQueries({ queryKey: openApiQueryKeys.applicationRecords() }),
        queryClient.cancelQueries({ queryKey: openApiQueryKeys.catalogLists() }),
        queryClient.cancelQueries({ queryKey: openApiQueryKeys.homeCatalog() }),
      ]);
      // 发布状态已变，旧详情不能继续决定试调资格。重读失败时由详情和试调页保留草稿并提供重试。
      await Promise.all([
        queryClient.resetQueries({ queryKey: openApiQueryKeys.catalogDetail(release.id) }),
        queryClient.invalidateQueries({ queryKey: openApiQueryKeys.catalogLists() }),
        queryClient.invalidateQueries({ queryKey: openApiQueryKeys.applicationRecords() }),
        queryClient.invalidateQueries({ queryKey: openApiQueryKeys.homeCatalog() }),
      ]);
      feedback.success('API 版本状态更新成功');
    },
  });
  const exportMutation = useCommandMutation({
    mutationFn: () => openApiPlatformApi.catalogExport(selectedKeys.map(String)),
    onSuccess: (blob) => {
      downloadBlob(blob, 'API接入文档.md');
      feedback.success('API 接入文档导出成功');
    },
  });
  const confirmStatus = async (release: OpenApiReleaseSummary) => {
    const offline = release.status === 'PUBLISHED';
    let description = (
      <>
        {release.name} {release.apiVersion}
      </>
    );
    if (offline) {
      impactTarget.current = release;
      setCheckingImpact(true);
      try {
        // 每次下线前重新核对授权范围，不能用旧快照或把查询失败当成零授权。
        const applications = await queryClient.fetchQuery({
          queryKey: openApiQueryKeys.catalogApplications(release.id),
          queryFn: ({ signal }) => openApiPlatformApi.catalogApplications(release.id, signal),
          staleTime: 0,
        });
        if (impactTarget.current !== release) return;
        description = <OfflineImpact release={release} applications={applications} />;
      } catch {
        // 统一查询反馈已展示失败原因，保留选择供重试。
        return;
      } finally {
        setCheckingImpact(false);
      }
    }
    void confirmOperation({
      type: offline ? 'warning' : 'normal',
      title: `确认${offline ? '下线' : '发布'} API 版本？`,
      description,
      confirmText: offline ? '下线' : '发布',
      onConfirm: () => statusMutation.mutateAsync(release),
    });
  };
  const columns: ColumnsType<OpenApiReleaseSummary> = [
    {
      ellipsis: true,
      title: 'API 名称',
      dataIndex: 'name',
      width: 220,
      render: (value: string, release) => (
        <Button
          type="link"
          size="small"
          onClick={() =>
            openBillTab(
              props.appNumber,
              componentKeys.openApiCatalogDetail,
              release.id,
              OperationType.VIEW,
            )
          }
        >
          {value}
        </Button>
      ),
    },
    { ellipsis: true, title: 'API 编码', dataIndex: 'apiNumber', width: 220 },
    { ellipsis: true, title: '版本', dataIndex: 'apiVersion', width: 90 },
    { ellipsis: true, title: '方法', dataIndex: 'httpMethod', width: 90 },
    { ellipsis: true, title: '路径', dataIndex: 'path' },
    { ellipsis: true, title: '功能', dataIndex: 'featureName', width: 140 },
    { ellipsis: true, title: '所属应用', dataIndex: 'applicationName', width: 160 },
    {
      ellipsis: true,
      title: '状态',
      dataIndex: 'status',
      width: 100,
      render: (status: OpenApiRelease['status']) => (
        <Tag
          color={status === 'PUBLISHED' ? 'success' : status === 'DRAFT' ? 'processing' : 'default'}
        >
          {statusLabels[status]}
        </Tag>
      ),
    },
    {
      ellipsis: true,
      title: '代码注册',
      dataIndex: 'registrationStatus',
      width: 120,
      render: (_, release) => <OpenApiRegistrationTag release={release} />,
    },
  ];
  return (
    <>
      <ListPage<OpenApiReleaseSummary>
        {...props}
        title="API 文档"
        access={openApiCatalogAccess}
        loading={hierarchyQuery.isLoading || list.query.isLoading}
        error={hierarchyError ?? (scopeReady ? getBlockingQueryError(list.query) : null)}
        onRetry={() => (scopeReady ? refreshCatalog() : hierarchyQuery.refetch())}
        total={list.total}
        pageNum={list.pageNum}
        pageSize={list.pageSize}
        quickSearchPlaceholder="搜索 API 编码/名称/操作标识"
        columnSettingsKey="sys/openapi/catalog/list"
        tableNotice={batchLimitNotice}
        treePanel={
          <ListTreePanel>
            <ListTree
              treeData={catalogTree as unknown as DataNode[]}
              fieldNames={{ key: 'key', title: 'title', children: 'children' }}
              selectedKeys={effectiveTreeKey ? [effectiveTreeKey] : []}
              onSelect={(keys) => {
                const nextKey = String(keys[0]);
                if (nextKey === effectiveTreeKey) return;
                setTreeKey(nextKey);
                list.resetPage();
              }}
              virtual={false}
              showLine={false}
              defaultExpandAll
              blockNode
            />
          </ListTreePanel>
        }
        toolbarActions={[
          { builtin: 'refresh' },
          {
            key: 'export',
            label: '导出接入文档',
            permission: openApiCatalogAccess.permissions.listPage,
            disabled: selectedKeys.length === 0 || Boolean(batchLimitNotice),
            loading: exportMutation.isPending,
            onClick: () => exportMutation.mutate(),
          },
          {
            key: 'publish',
            label: selected?.status === 'PUBLISHED' ? '下线版本' : '发布版本',
            permission: openApiCatalogAccess.permissions.publish,
            disabled:
              !selected ||
              (selected.status !== 'PUBLISHED' && selected.registrationStatus !== 'MATCHED'),
            danger: selected?.status === 'PUBLISHED',
            loading: statusMutation.isPending || checkingImpact,
            onClick: () => selected && void confirmStatus(selected),
          },
          ...(canViewApplications
            ? [
                {
                  key: 'applications',
                  label: '已授权应用',
                  disabled: !selected || checkingImpact,
                  onClick: () => setApplicationsRelease(selected),
                },
              ]
            : []),
          ...(openInvocations
            ? [
                {
                  key: 'invocations',
                  label: '调用记录',
                  disabled: !selected,
                  onClick: () =>
                    selected &&
                    openInvocations({
                      operationKey: selected.operationKey,
                      scopeLabel: `${selected.name} ${selected.apiVersion}（${selected.apiNumber}）`,
                    }),
                },
              ]
            : []),
        ]}
        onRefresh={() => Promise.all([refreshCatalog(), hierarchyQuery.refetch()])}
        onQuickSearch={list.onSearch}
        onPageChange={list.onPageChange}
        rowKey="id"
        columns={columns}
        expandedFilterFields={['status']}
        columnFeatures={columnFeatures}
        {...list.columnQueryProps}
        dataSource={list.records}
        selectMode="checkbox"
        selectedRowKeys={selectedKeys}
        onSelectChange={setSelectedKeys}
      />
      {canViewApplications && applicationsRelease && (
        <OpenApiCatalogApplications
          release={applicationsRelease}
          onClose={() => setApplicationsRelease(undefined)}
        />
      )}
    </>
  );
};

export default OpenApiCatalogPage;
