import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { Button, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useQueryClient } from '@tanstack/react-query';
import ListPage from '@/domain/common/page/list/ListPage';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { useWorkbenchStore } from '@/stores/workbench';
import { openApiPlatformApi } from '../api';
import { openApiApplicationAccess } from '../permissions';
import { openApiQueryKeys } from '../queryKeys';
import { useInvocationNavigation } from '../invocation/useInvocationNavigation';
import type { OpenApiApplication } from '../types';

const columnFeatures: ListColumnFeatures = {
  number: { label: '系统编码', filter: { type: 'string' } },
  name: { label: '系统名称', filter: { type: 'string' } },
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

const OpenApiApplicationListPage = (props: PageComponentProps) => {
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const openAddNewTab = useWorkbenchStore((state) => state.openAddNewTab);
  const openInvocations = useInvocationNavigation(props.appNumber, props.active);
  const { can } = usePermissionAccess(openApiApplicationAccess.prefix);
  const queryClient = useQueryClient();
  const confirmOperation = useOperationConfirm();
  const feedback = useOperationFeedback();
  const list = useListPageQuery({
    queryKey: openApiQueryKeys.applicationList({}),
    queryFn: openApiPlatformApi.applicationList,
  });
  const {
    selectedRowKeys: selectedKeys,
    setSelectedRowKeys: setSelectedKeys,
    singleSelectedRecord: selected,
  } = useListSelection(list.records, list.selectionScope);
  const toggle = useCommandMutation({
    mutationFn: async (record: OpenApiApplication) =>
      openApiPlatformApi.applicationEnable({
        id: record.id,
        version: record.version,
        enabled: !record.enabled,
      }),
    onSuccess: async () => {
      setSelectedKeys([]);
      const applications = { queryKey: openApiQueryKeys.applications() };
      const home = { queryKey: openApiQueryKeys.homeApplications() };
      // 应用状态同时影响首页计数、详情、试调候选和授权清单，先撤销未完成的首次读取。
      await Promise.all([queryClient.cancelQueries(applications), queryClient.cancelQueries(home)]);
      await Promise.all([
        queryClient.invalidateQueries(applications),
        queryClient.invalidateQueries(home),
      ]);
      feedback.success('状态更新成功');
    },
  });
  const columns: ColumnsType<OpenApiApplication> = [
    {
      ellipsis: true,
      title: '系统编码',
      dataIndex: 'number',
      width: 150,
      render: (value: string, record) =>
        can(openApiApplicationAccess.permissions.detail) ? (
          <Button
            type="link"
            size="small"
            onClick={() =>
              openBillTab(
                props.appNumber,
                componentKeys.openApiApplicationEdit,
                record.id,
                OperationType.EDIT,
              )
            }
          >
            {value}
          </Button>
        ) : (
          value
        ),
    },
    { ellipsis: true, title: '系统名称', dataIndex: 'name', width: 180 },
    {
      ellipsis: true,
      title: '状态',
      dataIndex: 'enabled',
      width: 90,
      render: (enabled: boolean) => (
        <Tag color={enabled ? 'success' : 'default'}>{enabled ? '启用' : '停用'}</Tag>
      ),
    },
    {
      ellipsis: true,
      title: '有效凭据',
      dataIndex: 'validCredentialCount',
      width: 180,
      render: (count: number, record) => {
        if (count === 0) return <Tag color="warning">无有效凭据</Tag>;
        const expiring = record.expiringCredentialCount ?? 0;
        return expiring > 0 ? (
          <>
            {count} <Tag color="warning">{expiring} 个 7 天内到期</Tag>
          </>
        ) : (
          count
        );
      },
    },
    {
      ellipsis: true,
      title: '已授权 API',
      dataIndex: 'grantCount',
      width: 160,
      render: (count: number, record) => {
        if (count === 0) return <Tag color="warning">未授权</Tag>;
        return record.availableGrantCount !== count ? (
          <>
            {count} <Tag color="warning">{record.availableGrantCount} 个可用</Tag>
          </>
        ) : (
          count
        );
      },
    },
    {
      ellipsis: true,
      title: '最近使用时间',
      dataIndex: 'lastUsedAt',
      width: 180,
      render: (value?: string) => value ?? '—',
    },
    {
      ellipsis: true,
      title: '认证',
      dataIndex: 'authenticationType',
      width: 140,
      render: () => 'HMAC-SHA256',
    },
    {
      ellipsis: true,
      title: '报文加密',
      dataIndex: 'encryptionAlgorithm',
      width: 140,
      render: (value: string) =>
        ({ NONE: '无加密', AES_256_GCM: 'AES-256-GCM', SM4_GCM: 'SM4-GCM' })[value] ?? value,
    },
    {
      ellipsis: true,
      title: 'IP 策略',
      dataIndex: 'ipPolicyMode',
      width: 110,
      render: (value: string) =>
        ({ DISABLED: '不限制', WHITELIST: '白名单', BLACKLIST: '黑名单' })[value] ?? value,
    },
    { title: '描述', dataIndex: 'description', ellipsis: true },
  ];
  return (
    <ListPage<OpenApiApplication>
      {...props}
      title="第三方应用"
      access={openApiApplicationAccess}
      loading={list.query.isLoading}
      error={getBlockingQueryError(list.query) as Error | null}
      onRetry={() => list.query.refetch()}
      total={list.total}
      pageNum={list.pageNum}
      pageSize={list.pageSize}
      quickSearchPlaceholder="搜索系统编码/名称"
      columnSettingsKey="sys/openapi/application/list"
      onAddNew={
        can(openApiApplicationAccess.permissions.grant)
          ? () => openAddNewTab(props.appNumber, componentKeys.openApiApplicationEdit)
          : undefined
      }
      toolbarActions={[
        { builtin: 'add' },
        {
          key: 'enable',
          label: selected?.enabled ? '停用' : '启用',
          permission: openApiApplicationAccess.permissions.enable,
          disabled: !selected,
          loading: toggle.isPending,
          onClick: () =>
            selected &&
            void confirmOperation({
              type: selected.enabled ? 'warning' : 'normal',
              title: `确认${selected.enabled ? '停用' : '启用'}第三方应用？`,
              description: selected.name,
              confirmText: selected.enabled ? '停用' : '启用',
              onConfirm: () => toggle.mutateAsync(selected),
            }),
        },
        ...(openInvocations
          ? [
              {
                key: 'invocations',
                label: '调用记录',
                disabled: !selected,
                onClick: () =>
                  selected &&
                  openInvocations({
                    applicationId: selected.id,
                    scopeLabel: `${selected.name}（${selected.number}）`,
                  }),
              },
            ]
          : []),
        { builtin: 'refresh' },
      ]}
      onRefresh={list.onRefresh}
      onQuickSearch={list.onSearch}
      onPageChange={list.onPageChange}
      rowKey="id"
      columns={columns}
      expandedFilterFields={['enabled']}
      columnFeatures={columnFeatures}
      {...list.columnQueryProps}
      dataSource={list.records}
      selectMode="checkbox"
      selectedRowKeys={selectedKeys}
      onSelectChange={setSelectedKeys}
    />
  );
};

export default OpenApiApplicationListPage;
