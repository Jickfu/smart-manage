import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { getCurrentSession } from '@/api/user';
import { useUserStore } from '@/stores/user';
import { useMemo, useState } from 'react';
import { Button, Checkbox, Input, Tag } from 'antd';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import type { DataNode } from 'antd/es/tree';
import type { ColumnsType } from 'antd/es/table';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import ListPage from '@/domain/common/page/list/ListPage';
import ListTreePanel from '@/domain/common/page/list/ListTreePanel';
import ListTree from '@/domain/common/page/list/ListTree';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import type { PageComponentProps } from '@/domain/common/page/types';
import { orgApi } from './api';
import OrgEditModal from './OrgEditModal';
import { confirmOrgImpact, stateLabels } from './OrgImpact';
import { orgAccess } from './permissions';
import { userQueryKeys } from '../user/queryKeys';
import { orgQueryKeys } from './queryKeys';
import type { OrgListVO, OrgStateAction, OrgStateForm, OrgTreeNode, OrgType } from './types';
import './OrgListPage.css';
import type { ListColumnFeatures, ListFilterCondition } from '@/domain/common/page/list/listQuery';

const columnFeatures: ListColumnFeatures = {
  number: { label: '编码', filter: { type: 'string' } },
  name: { label: '名称', filter: { type: 'string' } },
  namePath: { label: '长名称', filter: { type: 'string' } },
  orgType: {
    label: '组织类型',
    filter: {
      type: 'enum',
      options: [
        { label: '集团', value: 'GROUP' },
        { label: '公司', value: 'COMPANY' },
        { label: '部门', value: 'DEPARTMENT' },
      ],
    },
  },
  enabled: {
    label: '使用状态',
    filter: {
      type: 'boolean',
      options: [
        { label: '启用', value: true },
        { label: '禁用', value: false },
      ],
    },
  },
  archived: {
    label: '封存状态',
    filter: {
      type: 'boolean',
      options: [
        { label: '已封存', value: true },
        { label: '未封存', value: false },
      ],
    },
  },
  archivedAt: { label: '封存日期', filter: { type: 'date' } },
  description: { label: '描述', filter: { type: 'string' } },
};

// 取消显示封存时，不能遗留与默认“未封存”范围互斥的列表条件。
const requiresArchived = (condition: ListFilterCondition) =>
  condition.field === 'archivedAt' ||
  (condition.field === 'archived' && condition.values?.includes(true));

const ORG_TYPE_LABELS: Record<OrgType, string> = {
  GROUP: '集团',
  COMPANY: '公司',
  DEPARTMENT: '部门',
};

const toTreeNode = (node: OrgTreeNode): DataNode => ({
  key: node.id,
  title: node.archived ? `${node.name}（已封存）` : node.name,
  children: node.children.map(toTreeNode),
});

const filterTree = (nodes: OrgTreeNode[], keyword: string): OrgTreeNode[] => {
  const normalizedKeyword = keyword.trim().toLowerCase();
  if (!normalizedKeyword) return nodes;
  return nodes.flatMap((node) => {
    const children = filterTree(node.children, normalizedKeyword);
    const matches =
      node.name.toLowerCase().includes(normalizedKeyword) ||
      node.number.toLowerCase().includes(normalizedKeyword);
    return matches || children.length > 0 ? [{ ...node, children }] : [];
  });
};

const flattenTree = (nodes: OrgTreeNode[]): OrgTreeNode[] => {
  const result: OrgTreeNode[] = [];
  const visit = (items: OrgTreeNode[]) => {
    for (const item of items) {
      result.push(item);
      visit(item.children);
    }
  };
  visit(nodes);
  return result;
};

// 上级改名、移动或变更类型也可能改变任职路径和所属公司，按服务端会话重新解析。
async function refreshOrganizationProfile() {
  const before = useUserStore.getState();
  if (!before.userInfo?.currentOrgId || !before.csrfToken) return;
  const { data } = await getCurrentSession();
  const current = useUserStore.getState();
  const user = current.userInfo;
  // 仅更新原会话、原组织的组织资料，保留请求期间修改的头像、主题和联系方式。
  if (
    current.csrfToken !== before.csrfToken ||
    data.csrfToken !== current.csrfToken ||
    user?.id !== before.userInfo.id ||
    String(data.user.id) !== user.id ||
    user.currentOrgId !== before.userInfo.currentOrgId ||
    String(data.user.currentOrgId) !== user.currentOrgId
  ) {
    return;
  }
  const { currentOrgName, companyName, rootOrgName, assignments } = data.user;
  current.setUserInfo({ ...user, currentOrgName, companyName, rootOrgName, assignments });
}

const OrgListPage = (props: PageComponentProps) => {
  const confirmOperation = useOperationConfirm();
  const feedback = useOperationFeedback();
  const { can } = usePermissionAccess(orgAccess.prefix);
  const canDetail = can(orgAccess.permissions.detail);
  const canSave = can(orgAccess.permissions.save);
  const queryClient = useQueryClient();
  const [selectedTreeKey, setSelectedTreeKey] = useState<string>();
  const [treeKeyword, setTreeKeyword] = useState('');
  const [includeDescendants, setIncludeDescendants] = useState(false);
  const [showArchived, setShowArchived] = useState(false);
  const [modalOpen, setModalOpen] = useState(false);
  const [editingId, setEditingId] = useState<string | null>(null);
  const treeQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: orgQueryKeys.tree(showArchived),
    queryFn: () => orgApi.tree(showArchived),
  });
  const flatTreeNodes = useMemo(() => flattenTree(treeQuery.data ?? []), [treeQuery.data]);
  const effectiveTreeKey = flatTreeNodes.some((node) => node.id === selectedTreeKey)
    ? selectedTreeKey
    : treeQuery.data?.[0]?.id;
  // 初始默认节点也属于用户当前范围，后续显示封存、排序变化时优先保留该节点。
  if (treeQuery.data && selectedTreeKey !== effectiveTreeKey) setSelectedTreeKey(effectiveTreeKey);
  const selectedTreeOrg = flatTreeNodes.find((node) => node.id === effectiveTreeKey);
  const defaultParent = useMemo(
    () =>
      selectedTreeOrg && !selectedTreeOrg.archived
        ? {
            id: selectedTreeOrg.id,
            number: selectedTreeOrg.number,
            name: selectedTreeOrg.name,
            orgType: selectedTreeOrg.orgType,
          }
        : undefined,
    [selectedTreeOrg],
  );
  const visibleTree = useMemo(
    () => filterTree(treeQuery.data ?? [], treeKeyword).map(toTreeNode),
    [treeQuery.data, treeKeyword],
  );
  const listScope = {
    ...(effectiveTreeKey ? { parentId: effectiveTreeKey } : {}),
    includeDescendants,
    showArchived,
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
    enabled: treeQuery.data !== undefined && !getBlockingQueryError(treeQuery),
    queryKey: orgQueryKeys.list(listScope),
    queryFn: (params) => orgApi.listPage({ ...params, ...listScope }),
  });
  const { selectedRowKeys, setSelectedRowKeys, selectedRecords } = useListSelection(
    records,
    selectionScope,
  );

  const refreshCurrent = () => {
    void treeQuery.refetch();
    if (query.isEnabled) onRefresh();
  };
  const refreshAll = async () => {
    setSelectedRowKeys([]);
    // 移动部门会改变“包含下级”用户列表的成员，改名和启停也影响详情、任职工作区与授权解释。
    await refreshEditQueries(queryClient, [
      orgQueryKeys.all,
      userQueryKeys.all,
      ['authorization-query'],
    ]);
  };
  type StateCommand = { action: OrgStateAction; form: OrgStateForm; affectsCurrent: boolean };
  const stateMutation = useCommandMutation({
    mutationFn: ({ action, form }: StateCommand) => orgApi.changeState(action, form),
    onSuccess: async (_, { action, affectsCurrent }) => {
      if (affectsCurrent) {
        // 当前上下文的业务请求会被拒绝。保留页面和草稿，切换组织后再重新加载。
        setSelectedRowKeys([]);
        await queryClient.invalidateQueries({ refetchType: 'none' });
        feedback.warning(
          `当前任职组织已${stateLabels[action]}，请从右上角头像切换组织后继续操作。`,
          {
            autoClose: false,
          },
        );
        return;
      }
      // 其他任职组织的启停也会增减个人资料中的有效兼职，解封后仍为禁用。
      await Promise.all([refreshAll(), action !== 'unarchive' && refreshOrganizationProfile()]);
      feedback.success('组织' + stateLabels[action] + '成功');
    },
  });
  const preview = useCommandMutation({
    mutationFn: ({ action, form }: StateCommand) => orgApi.previewState(action, form),
    onSuccess: async (impact, command) => {
      if (
        await confirmOrgImpact(confirmOperation, command.action, impact, {
          affectsCurrent: command.affectsCurrent,
        })
      ) {
        stateMutation.mutate(command);
      }
    },
  });
  const pending = stateMutation.isPending || preview.isPending;
  const hasArchived = selectedRecords.some((record) => record.archived);
  const stateAction = (action: OrgStateAction, unavailable: boolean) => ({
    key: action,
    label: stateLabels[action],
    permission: orgAccess.permissions[action],
    disabled: pending || !selectedRecords.length || unavailable,
    loading: pending && preview.variables?.action === action,
    danger: action === 'archive',
    onClick: () => {
      // 预览和执行共享同一份跨页快照，确认期间不重取页面上的勾选或新版本。
      const items = selectedRecords.map(({ id, version }) => ({ id, version }));
      const currentOrgId = useUserStore.getState().userInfo?.currentOrgId;
      const affectsCurrent =
        (action === 'disable' || action === 'archive') &&
        items.some(({ id }) => id === currentOrgId);
      preview.mutate({ action, form: { items }, affectsCurrent });
    },
  });

  const openEdit = (id: string | null) => {
    setEditingId(id);
    setModalOpen(true);
  };
  const columns: ColumnsType<OrgListVO> = [
    {
      ellipsis: true,
      title: '编码',
      dataIndex: 'number',
      width: 160,
      render: (text, record) =>
        canDetail ? (
          <Button type="link" size="small" onClick={() => openEdit(record.id)}>
            {text}
          </Button>
        ) : (
          text
        ),
    },
    { ellipsis: true, title: '名称', dataIndex: 'name', width: 180 },
    { title: '长名称', dataIndex: 'namePath', ellipsis: true },
    {
      ellipsis: true,
      title: '组织类型',
      dataIndex: 'orgType',
      width: 100,
      render: (value: OrgType) => ORG_TYPE_LABELS[value],
    },
    { ellipsis: true, title: '排序', dataIndex: 'sort', width: 80 },
    {
      ellipsis: true,
      title: '使用状态',
      dataIndex: 'enabled',
      width: 100,
      render: (value: boolean) => (value ? <Tag color="green">启用</Tag> : <Tag>禁用</Tag>),
    },
    {
      ellipsis: true,
      title: '封存状态',
      dataIndex: 'archived',
      width: 100,
      render: (value: boolean) => (value ? <Tag color="orange">已封存</Tag> : <Tag>未封存</Tag>),
    },
    {
      ellipsis: true,
      title: '封存日期',
      dataIndex: 'archivedAt',
      width: 120,
      render: (value?: string) => value?.slice(0, 10) ?? '-',
    },
    { title: '描述', dataIndex: 'description', width: 220, ellipsis: true },
  ];

  const treePanel = (
    <ListTreePanel
      header={
        <Input.Search
          className="sm-org-tree-search"
          placeholder="搜索编码/名称"
          allowClear
          onChange={(event) => setTreeKeyword(event.target.value)}
        />
      }
      footer={
        <div className="sm-org-tree-options">
          <Checkbox
            checked={includeDescendants}
            onChange={(event) => {
              setIncludeDescendants(event.target.checked);
              resetPage();
              setSelectedRowKeys([]);
            }}
          >
            包含下级
          </Checkbox>
          <Checkbox
            checked={showArchived}
            onChange={(event) => {
              setShowArchived(event.target.checked);
              if (!event.target.checked) {
                columnQueryProps.onColumnFiltersChange(
                  columnQueryProps.columnFilters.filter(
                    (condition) => !requiresArchived(condition),
                  ),
                );
              }
              resetPage();
              setSelectedRowKeys([]);
            }}
          >
            显示封存
          </Checkbox>
        </div>
      }
    >
      <ListTree
        virtual={false}
        blockNode
        defaultExpandAll
        searchKeyword={treeKeyword}
        selectedKeys={effectiveTreeKey ? [effectiveTreeKey] : []}
        treeData={visibleTree}
        onSelect={(keys) => {
          const nextKey = String(keys[0]);
          if (nextKey === effectiveTreeKey) return;
          setSelectedTreeKey(nextKey);
          resetPage();
          setSelectedRowKeys([]);
        }}
      />
    </ListTreePanel>
  );

  return (
    <>
      <ListPage<OrgListVO>
        {...props}
        title="组织管理"
        access={orgAccess}
        treePanel={treePanel}
        loading={query.isLoading || treeQuery.isLoading}
        error={getBlockingQueryError(treeQuery) ?? getBlockingQueryError(query)}
        onRetry={refreshCurrent}
        total={total}
        pageNum={pageNum}
        pageSize={pageSize}
        quickSearchPlaceholder="全局搜索编码/名称/长名称"
        filterSummary={keyword ? `关键字：${keyword}` : undefined}
        tableNotice={
          hasArchived || selectedTreeOrg?.archived
            ? {
                key: 'archived-organization',
                title: '已封存组织仅可查看，不能作为上级。请先解封，再按需启用。',
              }
            : undefined
        }
        toolbarActions={[
          {
            key: 'add',
            label: '新增',
            permission: orgAccess.permissions.save,
            disabled: pending || treeQuery.isPending || selectedTreeOrg?.archived,
            onClick: () => openEdit(null),
          },
          {
            key: 'edit',
            label: '编辑',
            permission: orgAccess.permissions.save,
            disabled: !canDetail || pending || selectedRecords.length !== 1 || hasArchived,
            onClick: () => {
              const record = selectedRecords[0];
              if (record) openEdit(record.id);
            },
          },
          stateAction('enable', hasArchived || selectedRecords.every((record) => record.enabled)),
          stateAction('disable', hasArchived || selectedRecords.every((record) => !record.enabled)),
          { builtin: 'refresh' },
          stateAction(
            'unarchive',
            selectedRecords.some((record) => !record.archived),
          ),
          stateAction('archive', hasArchived),
        ]}
        onRefresh={refreshCurrent}
        onQuickSearch={onSearch}
        onPageChange={onPageChange}
        rowKey="id"
        columns={columns}
        expandedFilterFields={['orgType', 'enabled', 'archived']}
        columnFeatures={columnFeatures}
        {...columnQueryProps}
        onColumnFiltersChange={(filters) => {
          if (filters.some(requiresArchived)) setShowArchived(true);
          columnQueryProps.onColumnFiltersChange(filters);
        }}
        dataSource={records}
        selectMode="checkbox"
        selectedRowKeys={selectedRowKeys}
        onSelectChange={setSelectedRowKeys}
      />
      <OrgEditModal
        open={modalOpen}
        orgId={editingId}
        readOnly={!canSave}
        defaultParent={defaultParent}
        onClose={() => setModalOpen(false)}
        onSaved={async (structureChanged) => {
          setModalOpen(false);
          await Promise.all([refreshAll(), structureChanged && refreshOrganizationProfile()]);
        }}
      />
    </>
  );
};

export default OrgListPage;
