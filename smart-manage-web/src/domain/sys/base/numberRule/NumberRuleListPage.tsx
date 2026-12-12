import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useState } from 'react';
import { Button, Tag } from 'antd';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import type { DataNode } from 'antd/es/tree';
import type { ColumnsType } from 'antd/es/table';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import ListPage from '@/domain/common/page/list/ListPage';
import ListTree from '@/domain/common/page/list/ListTree';
import ListTreePanel from '@/domain/common/page/list/ListTreePanel';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { formatOperationTargets } from '@/domain/common/component/formatOperationTargets';
import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useEnabledMutation } from '@/domain/common/page/command/useEnabledMutation';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { useWorkbenchStore } from '@/stores/workbench';
import { numberRuleApi } from './api';
import { numberRuleAccess } from './permissions';
import { numberRuleQueryKeys } from './queryKeys';
import { parseNumberRuleScopeKey } from './scopeTree';
import type { NumberRuleScope } from './scopeTree';
import type { NumberReference, NumberRuleVO } from './types';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';

const columnFeatures: ListColumnFeatures = {
  ruleKey: { label: '规则键', filter: { type: 'string' }, sorter: true },
  name: { label: '名称', filter: { type: 'string' }, sorter: true },
  featureName: { label: '功能', filter: { type: 'string' } },
  pattern: { label: '编号格式', filter: { type: 'string' } },
  scopeType: {
    label: '作用域',
    filter: {
      type: 'enum',
      options: [
        { label: '全局', value: 'GLOBAL' },
        { label: '组织', value: 'ORG' },
        { label: '分类', value: 'CATEGORY' },
      ],
    },
  },
  usageCount: { label: '引用数', filter: { type: 'number' }, sorter: true },
  defaultRule: {
    label: '默认规则',
    filter: {
      type: 'boolean',
      options: [
        { label: '默认', value: true },
        { label: '非默认', value: false },
      ],
    },
  },
  enabled: {
    label: '状态',
    filter: {
      type: 'boolean',
      options: [
        { label: '启用', value: true },
        { label: '禁用', value: false },
      ],
    },
  },
};

const buildTree = (references: NumberReference[]): DataNode[] => {
  const domains = new Map<string, DataNode & { children: DataNode[] }>();
  const apps = new Map<string, DataNode & { children: DataNode[] }>();
  const features = new Set<string>();
  for (const reference of references) {
    let domain = domains.get(reference.domainId);
    if (!domain) {
      domain = { key: `domain:${reference.domainId}`, title: reference.domainName, children: [] };
      domains.set(reference.domainId, domain);
    }
    let application = apps.get(reference.appId);
    if (!application) {
      application = { key: `app:${reference.appId}`, title: reference.appName, children: [] };
      apps.set(reference.appId, application);
      domain.children.push(application);
    }
    if (!features.has(reference.featureId)) {
      application.children.push({
        key: `feature:${reference.featureId}`,
        title: reference.featureName,
        isLeaf: true,
      });
      features.add(reference.featureId);
    }
  }
  return [{ key: 'all', title: '全部功能', children: [...domains.values()] }];
};

const NumberRuleListPage = (props: PageComponentProps) => {
  const feedback = useOperationFeedback();
  const confirmOperation = useOperationConfirm();
  const [scope, setScope] = useState<NumberRuleScope>({ type: 'all' });
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const openAddNewTab = useWorkbenchStore((state) => state.openAddNewTab);
  const queryClient = useQueryClient();
  const referencesQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: numberRuleQueryKeys.references(),
    queryFn: numberRuleApi.references,
  });
  const scopeParams = {
    domainId: scope.type === 'domain' ? scope.id : undefined,
    appId: scope.type === 'app' ? scope.id : undefined,
    featureId: scope.type === 'feature' ? scope.id : undefined,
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
    selectionScope,
    columnQueryProps,
  } = useListPageQuery({
    queryKey: numberRuleQueryKeys.list(scopeParams),
    queryFn: (params) => numberRuleApi.listPage({ ...params, ...scopeParams }),
  });
  const { selectedRowKeys, setSelectedRowKeys, selectedIds, selectedRecords, clearSelection } =
    useListSelection(records, selectionScope);
  const deleteMutation = useCommandMutation({
    mutationFn: ({ id, version }: { id: string; version: number }) =>
      numberRuleApi.delete(id, version),
    onSuccess: async () => {
      clearSelection();
      await queryClient.invalidateQueries({ queryKey: numberRuleQueryKeys.all });
      feedback.success('删除成功');
    },
  });
  const enabledMutation = useEnabledMutation(numberRuleApi.setEnabled, async () => {
    clearSelection();
    await queryClient.invalidateQueries({ queryKey: numberRuleQueryKeys.all });
  });
  const setDefaultMutation = useCommandMutation({
    mutationFn: numberRuleApi.setDefault,
    onSuccess: async () => {
      clearSelection();
      await queryClient.invalidateQueries({ queryKey: numberRuleQueryKeys.all });
      feedback.success('默认规则已切换');
    },
  });
  const columns: ColumnsType<NumberRuleVO> = [
    {
      ellipsis: true,
      title: '规则键',
      dataIndex: 'ruleKey',
      width: 260,
      render: (value, record) => (
        <Button
          type="link"
          size="small"
          onClick={() =>
            openBillTab(
              props.appNumber,
              componentKeys.numberRuleEdit,
              record.id,
              OperationType.EDIT,
            )
          }
        >
          {value}
        </Button>
      ),
    },
    { ellipsis: true, title: '名称', dataIndex: 'name', width: 150 },
    { ellipsis: true, title: '功能', dataIndex: 'featureName', width: 150 },
    { ellipsis: true, title: '编号格式', dataIndex: 'pattern' },
    { ellipsis: true, title: '作用域', dataIndex: 'scopeType', width: 90 },
    { ellipsis: true, title: '引用数', dataIndex: 'usageCount', width: 80 },
    {
      ellipsis: true,
      title: '默认规则',
      dataIndex: 'defaultRule',
      width: 90,
      render: (value) => (value ? <Tag color="blue">默认</Tag> : '-'),
    },
    {
      ellipsis: true,
      title: '状态',
      dataIndex: 'enabled',
      width: 80,
      render: (enabled) => (enabled ? <Tag color="green">启用</Tag> : <Tag>停用</Tag>),
    },
  ];
  return (
    <ListPage<NumberRuleVO>
      {...props}
      title="编号规则"
      access={numberRuleAccess}
      loading={query.isLoading || referencesQuery.isLoading}
      error={
        (getBlockingQueryError(query) ?? getBlockingQueryError(referencesQuery)) as Error | null
      }
      onRetry={() => Promise.all([query.refetch(), referencesQuery.refetch()])}
      total={total}
      pageNum={pageNum}
      pageSize={pageSize}
      quickSearchPlaceholder="搜索规则键/名称"
      filterSummary={keyword ? `关键字：${keyword}` : undefined}
      treePanel={
        <ListTreePanel>
          <ListTree
            virtual={false}
            blockNode
            treeData={buildTree(referencesQuery.data ?? [])}
            defaultExpandedKeys={['all']}
            selectedKeys={[scope.type === 'all' ? 'all' : `${scope.type}:${scope.id}`]}
            onSelect={(keys) => {
              resetPage();
              setScope(parseNumberRuleScopeKey(keys[0]));
            }}
          />
        </ListTreePanel>
      }
      onAddNew={() => openAddNewTab(props.appNumber, componentKeys.numberRuleEdit)}
      onEnable={() => enabledMutation.mutate({ ids: selectedIds, enabled: true })}
      onDisable={() => {
        const commandIds = [...selectedIds];
        if (commandIds.length === 0) return;
        const targets = commandIds.map((id) => {
          const record = selectedRecords.find((item) => item.id === id);
          return record ? `${record.ruleKey} — ${record.name}` : `ID ${id}`;
        });
        void confirmOperation({
          type: 'warning',
          title: '确认停用所选编号规则？',
          description: `${formatOperationTargets(targets)}\n正在使用的规则会被后端拒绝停用，请先切换对应业务引用。`,
          confirmText: '停用',
          onConfirm: () => enabledMutation.mutateAsync({ ids: commandIds, enabled: false }),
        });
      }}
      enabledCommandLoading={enabledMutation.isPending}
      toolbarActions={[
        { builtin: 'add' },
        { builtin: 'enable' },
        { builtin: 'disable' },
        { builtin: 'refresh' },
        {
          key: 'setDefault',
          label: '设为默认',
          permission: numberRuleAccess.permissions.save,
          disabled:
            selectedRecords.length !== 1 ||
            !selectedRecords[0]?.enabled ||
            selectedRecords[0]?.defaultRule,
          loading: setDefaultMutation.isPending,
          onClick: () => {
            const record = selectedRecords[0];
            if (!record) return;
            void confirmOperation({
              type: 'normal',
              title: '确认切换默认编号规则？',
              description: `之后新生成的编号将使用：${record.name}`,
              confirmText: '设为默认',
              onConfirm: () => setDefaultMutation.mutateAsync(record.id),
            });
          },
        },
        {
          key: 'delete',
          label: '删除',
          permission: numberRuleAccess.permissions.delete,
          danger: true,
          disabled: selectedRowKeys.length !== 1 || selectedRecords[0]?.systemPreset,
          loading: deleteMutation.isPending,
          onClick: () => {
            const record = selectedRecords[0];
            if (!record) return;
            void confirmOperation({
              type: 'delete',
              title: '确认删除编号规则？',
              description: record.ruleKey,
              confirmText: '删除',
              onConfirm: () =>
                deleteMutation.mutateAsync({ id: record.id, version: record.version }),
            });
          },
        },
      ]}
      onRefresh={onRefresh}
      onQuickSearch={onSearch}
      onPageChange={onPageChange}
      rowKey="id"
      columns={columns}
      expandedFilterFields={['enabled', 'scopeType']}
      columnFeatures={columnFeatures}
      {...columnQueryProps}
      dataSource={records}
      selectMode="checkbox"
      selectedRowKeys={selectedRowKeys}
      onSelectChange={setSelectedRowKeys}
    />
  );
};

export default NumberRuleListPage;
