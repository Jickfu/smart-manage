import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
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
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { useWorkbenchStore } from '@/stores/workbench';
import { basicDataQueryKeys } from '../basicData/queryKeys';
import NumberRuleUsageModal from './NumberRuleUsageModal';
import { numberRuleApi } from './api';
import { numberRuleAccess } from './permissions';
import { numberRuleQueryKeys } from './queryKeys';
import { parseNumberRuleScopeKey } from './scopeTree';
import type { NumberRuleScope } from './scopeTree';
import {
  basicDataReferenceKey,
  numberScopeLabels,
  type NumberReference,
  type NumberRuleTarget,
  type NumberRuleVO,
} from './types';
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
      options: Object.entries(numberScopeLabels).map(([value, label]) => ({ value, label })),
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
        { label: '停用', value: false },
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

const NumberRuleListPage = (props: PageComponentProps) => (
  <NumberRuleBrowser key={props.context?.revision} {...props} />
);

const NumberRuleBrowser = (props: PageComponentProps) => {
  const { can } = usePermissionAccess(numberRuleAccess.prefix);
  const canView = can(numberRuleAccess.permissions.detail);
  const canEdit = can(numberRuleAccess.permissions.save);
  const [usageRule, setUsageRule] = useState<NumberRuleVO>();
  const confirmOperation = useOperationConfirm();
  const [selection, setScope] = useState<NumberRuleScope>();
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const openAddNewTab = useWorkbenchStore((state) => state.openAddNewTab);
  const queryClient = useQueryClient();
  const referencesQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: numberRuleQueryKeys.references(),
    queryFn: numberRuleApi.references,
  });
  // 投用检查只传稳定的功能键，本地编号目录负责解析当前环境的功能 ID。
  const featureKey = props.context?.featureKey;
  const target = featureKey
    ? referencesQuery.data?.find((reference) => reference.featureKey === featureKey)
    : undefined;
  const scope: NumberRuleScope =
    selection ?? (target ? { type: 'feature', id: target.featureId } : { type: 'all' });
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
    resetPage,
    selectionScope,
    columnQueryProps,
  } = useListPageQuery({
    enabled: !featureKey || !!referencesQuery.data,
    queryKey: numberRuleQueryKeys.list(scopeParams),
    queryFn: (params) => numberRuleApi.listPage({ ...params, ...scopeParams }),
  });
  const error = getBlockingQueryError(query) ?? getBlockingQueryError(referencesQuery);
  const { selectedRowKeys, setSelectedRowKeys, selectedRecords, clearSelection } = useListSelection(
    records,
    { ...selectionScope, blocked: Boolean(error) },
  );
  const selectedItems = selectedRecords.map(({ id, version }) => ({ id, version }));
  const refreshAfterCommand = async () => {
    clearSelection();
    await refreshEditQueries(queryClient, [
      numberRuleQueryKeys.all,
      basicDataQueryKeys.categories(),
    ]);
  };
  const deleteMutation = useCommandMutation({
    mutationFn: ({ id, version }: { id: string; version: number }) =>
      numberRuleApi.delete(id, version),
    onSuccess: refreshAfterCommand,
    successMessage: '删除成功',
  });
  const enabledMutation = useCommandMutation({
    mutationFn: ({ items, enabled }: { items: NumberRuleTarget[]; enabled: boolean }) =>
      numberRuleApi.setEnabled(items, enabled),
    successMessage: ({ enabled }) => (enabled ? '启用成功' : '停用成功'),
    onSuccess: refreshAfterCommand,
  });
  const setDefaultMutation = useCommandMutation({
    mutationFn: numberRuleApi.setDefault,
    onSuccess: refreshAfterCommand,
    successMessage: '默认规则已切换',
  });
  const columns: ColumnsType<NumberRuleVO> = [
    {
      ellipsis: true,
      title: '规则键',
      dataIndex: 'ruleKey',
      width: 260,
      render: (value, record) =>
        canView ? (
          <Button
            type="link"
            size="small"
            onClick={() =>
              openBillTab(
                props.appNumber,
                componentKeys.numberRuleEdit,
                record.id,
                canEdit && !record.managed ? OperationType.EDIT : OperationType.VIEW,
              )
            }
          >
            {value}
          </Button>
        ) : (
          value
        ),
    },
    { ellipsis: true, title: '名称', dataIndex: 'name', width: 150 },
    { ellipsis: true, title: '功能', dataIndex: 'featureName', width: 150 },
    {
      ellipsis: true,
      title: '维护方式',
      dataIndex: 'managed',
      width: 100,
      render: (value) => (value ? '随方案升级' : '本地维护'),
    },
    { ellipsis: true, title: '编号格式', dataIndex: 'pattern' },
    {
      ellipsis: true,
      title: '作用域',
      dataIndex: 'scopeType',
      width: 138,
      render: (value: NumberRuleVO['scopeType']) => numberScopeLabels[value],
    },
    {
      ellipsis: true,
      title: '引用数',
      dataIndex: 'usageCount',
      width: 96,
      render: (count, record) =>
        canView ? (
          <Button
            type="link"
            size="small"
            title="查看引用情况"
            onClick={() => setUsageRule(record)}
          >
            {count}
          </Button>
        ) : (
          count
        ),
    },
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
    <>
      <ListPage<NumberRuleVO>
        {...props}
        title="编号规则"
        access={numberRuleAccess}
        loading={isInitialQueryPending(query, referencesQuery)}
        error={error}
        onRetry={() => Promise.all([query.refetch(), referencesQuery.refetch()])}
        total={total}
        pageNum={pageNum}
        pageSize={pageSize}
        tableNotice={
          featureKey && referencesQuery.data && !target && !selection
            ? {
                key: 'missing-number-reference',
                type: 'warning',
                title: '未找到该功能的编号引用，当前显示全部功能，请核对左侧目录。',
              }
            : undefined
        }
        quickSearchPlaceholder="搜索规则键/名称"
        filterSummary={keyword ? `关键字：${keyword}` : undefined}
        treePanel={
          <ListTreePanel>
            <ListTree
              virtual={false}
              blockNode
              treeData={buildTree(referencesQuery.data ?? [])}
              key={target?.featureId}
              defaultExpandedKeys={
                target ? ['all', 'domain:' + target.domainId, 'app:' + target.appId] : ['all']
              }
              selectedKeys={[scope.type === 'all' ? 'all' : `${scope.type}:${scope.id}`]}
              onSelect={(keys) => {
                resetPage();
                setScope(parseNumberRuleScopeKey(keys[0]));
              }}
            />
          </ListTreePanel>
        }
        onAddNew={() =>
          openAddNewTab(
            props.appNumber,
            componentKeys.numberRuleEdit,
            scope.type === 'all' ? undefined : { [scope.type + 'Id']: scope.id },
          )
        }
        onEnable={() => enabledMutation.mutate({ items: selectedItems, enabled: true })}
        onDisable={() => {
          if (selectedItems.length === 0) return;
          const targets = selectedRecords.map((record) => `${record.ruleKey} — ${record.name}`);
          void confirmOperation({
            type: 'warning',
            title: '确认停用所选编号规则？',
            description: `${formatOperationTargets(targets)}\n默认规则和自动编号分类使用的规则不能停用。手工编号分类可保留绑定。`,
            confirmText: '停用',
            onConfirm: () => enabledMutation.mutateAsync({ items: selectedItems, enabled: false }),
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
              selectedRecords[0]?.ruleSource === 'MANAGED' ||
              selectedRecords[0]?.defaultRule,
            loading: setDefaultMutation.isPending,
            onClick: () => {
              const record = selectedRecords[0];
              if (!record) return;
              const { id, version, referenceVersion } = record;
              const impact =
                record.referenceKey === basicDataReferenceKey
                  ? '新增分类将默认选择此规则，已有分类仍使用原绑定规则。'
                  : record.ruleSource === 'LOCAL'
                    ? `「${record.featureName}」后续新增时使用此规则，已保存的编号保持不变。`
                    : '后续按默认规则取号时生效，请核对格式、作用域和起始值，避免与历史编号重复。';
              void confirmOperation({
                type: 'warning',
                title: '确认切换默认编号规则？',
                description: `${record.referenceName} → ${record.name}（${record.pattern}）\n${impact}`,
                confirmText: '设为默认',
                onConfirm: () => setDefaultMutation.mutateAsync({ id, version, referenceVersion }),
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
        onRefresh={() => {
          clearSelection();
          return Promise.all([query.refetch(), referencesQuery.refetch()]);
        }}
        onQuickSearch={onSearch}
        onPageChange={onPageChange}
        rowKey="id"
        columns={columns}
        expandedFilterFields={['enabled', 'scopeType']}
        columnFeatures={columnFeatures}
        {...columnQueryProps}
        dataSource={records}
        selectMode="checkbox"
        isRowSelectable={(record) => !record.managed}
        selectedRowKeys={selectedRowKeys}
        onSelectChange={setSelectedRowKeys}
      />
      {usageRule && canView && !error && (
        <NumberRuleUsageModal
          rule={usageRule}
          appNumber={props.appNumber}
          onClose={() => setUsageRule(undefined)}
        />
      )}
    </>
  );
};

export default NumberRuleListPage;
