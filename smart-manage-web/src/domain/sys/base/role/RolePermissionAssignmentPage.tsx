import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useLayoutEffect, useMemo, useRef, useState } from 'react';
import { Button, Checkbox, Table } from 'antd';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import type { ColumnsType } from 'antd/es/table';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { AssignmentPage } from '@/domain/common/page/assignment/AssignmentPage';
import { AssignmentSelectionPanel } from '@/domain/common/page/assignment/AssignmentSelectionPanel';
import {
  getAssignmentSelectionDiff,
  replaceAssignmentScope,
} from '@/domain/common/page/assignment/assignmentSelection';
import ListTree from '@/domain/common/page/list/ListTree';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useWorkbenchStore } from '@/stores/workbench';
import { PageNotice } from '@/domain/common/component/PageNotice';
import type { PermissionListAllVO } from '@/domain/sys/base/permission/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { roleApi } from './api';
import {
  buildPermissionAssignmentTree,
  getPermissionAssignmentScopeLabel,
  getRolePermissionOptions,
  parsePermissionAssignmentScope,
  permissionAssignmentScopeKey,
  resolvePermissionAssignmentScope,
} from './permissionAssignment';
import type { PermissionAssignmentScope } from './permissionAssignment';
import { roleAccess } from './permissions';
import { roleQueryKeys } from './queryKeys';
import type { RolePermissionWorkspace } from './types';
import {
  confirmRoleRefresh,
  isAssignmentConflict,
  submitRoleAssignment,
} from './assignmentRecovery';
import { missingPermissionDependencies } from './permissionDependencies';
import { refreshAuthorization } from './refreshAuthorization';
import './RolePermissionAssignmentPage.css';

const EMPTY_IDS: string[] = [];
const EMPTY_PERMISSIONS: PermissionListAllVO[] = [];

/** 角色权限分配专用页面。 */
const RolePermissionAssignmentPage = ({ appNumber, tabKey, billId }: PageComponentProps) => {
  const confirmOperation = useOperationConfirm();
  const queryClient = useQueryClient();
  const [draft, setDraft] = useState<{
    expectedDefaultRole: boolean;
    expectedPermissionIds: string[];
    permissionIds: string[];
  }>();
  const [selectedScope, setScope] = useState<PermissionAssignmentScope>({ type: 'all' });
  const [keyword, setKeyword] = useState('');
  const [onlySelected, setOnlySelected] = useState(false);
  const queryKey = roleQueryKeys.permissionWorkspace(billId);
  const workspace = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey,
    queryFn: () => roleApi.permissionWorkspace(billId!),
    enabled: Boolean(billId),
  });
  // 首次改动时同时固定旧授权和目标集合，后台刷新不得替换编辑基线。
  const initialIds = draft?.expectedPermissionIds ?? workspace.data?.permissionIds ?? EMPTY_IDS;
  const defaultRole = draft?.expectedDefaultRole ?? workspace.data?.defaultRole ?? false;
  const checkedIds = draft?.permissionIds ?? initialIds;
  const checkedIdSet = useMemo(() => new Set(checkedIds), [checkedIds]);
  const permissions = useMemo(
    () => getRolePermissionOptions(workspace.data?.permissions ?? EMPTY_PERMISSIONS, initialIds),
    [workspace.data?.permissions, initialIds],
  );
  const missing = useMemo(
    () =>
      missingPermissionDependencies(
        permissions,
        checkedIds,
        workspace.data?.menuDependencies ?? [],
      ),
    [permissions, checkedIds, workspace.data?.menuDependencies],
  );
  const treeData = useMemo(
    () => buildPermissionAssignmentTree(permissions, checkedIdSet),
    [checkedIdSet, permissions],
  );
  const { scope, scopePermissions } = useMemo(
    () => resolvePermissionAssignmentScope(permissions, selectedScope),
    [permissions, selectedScope],
  );
  const visiblePermissions = useMemo(() => {
    const normalizedKeyword = keyword.trim().toLowerCase();
    return scopePermissions.filter((permission) => {
      if (onlySelected && !checkedIdSet.has(permission.id)) return false;
      if (!normalizedKeyword) return true;
      return [
        permission.number,
        permission.name,
        permission.domainName,
        permission.appName,
        permission.featureName,
        permission.featureKey,
      ]
        .filter(Boolean)
        .some((value) => value!.toLowerCase().includes(normalizedKeyword));
    });
  }, [checkedIdSet, keyword, onlySelected, scopePermissions]);
  const visibleIds = visiblePermissions.map((permission) => permission.id);
  const visibleSelectedCount = visibleIds.filter((id) => checkedIdSet.has(id)).length;
  const allVisibleSelected = visibleIds.length > 0 && visibleSelectedCount === visibleIds.length;
  const selectionDiff = useMemo(
    () => getAssignmentSelectionDiff(initialIds, checkedIds),
    [checkedIds, initialIds],
  );
  const dirty = selectionDiff.addedIds.length > 0 || selectionDiff.removedIds.length > 0;
  const columns = useMemo<ColumnsType<PermissionListAllVO>>(() => {
    const result: ColumnsType<PermissionListAllVO> = [
      {
        ellipsis: true,
        title: '#',
        width: 44,
        align: 'center',
        className: 'sm-assignment-sequence-column',
        render: (_value, _record, index) => index + 1,
      },
      { ellipsis: true, title: '权限编码', dataIndex: 'number', width: 280 },
      {
        ellipsis: true,
        title: '权限名称',
        dataIndex: 'name',
        render: (name: string, permission) =>
          permission.administratorOnly ? name + '（仅管理员，可撤销）' : name,
      },
    ];
    if (scope.type === 'all' || scope.type === 'domain' || scope.type === 'app') {
      result.push({
        ellipsis: true,
        title: '所属功能',
        dataIndex: 'featureName',
        width: 180,
        render: (featureName) => featureName ?? '应用级权限',
      });
    }
    if (scope.type === 'all' || scope.type === 'domain') {
      result.push({ ellipsis: true, title: '所属应用', dataIndex: 'appName', width: 160 });
    }
    return result;
  }, [scope.type]);
  const mutation = useCommandMutation({
    mutationFn: roleApi.assignPermissions,
    successMessage: '权限分配成功',
    onSuccess: async (_, { roleId, permissionIds }) => {
      await queryClient.cancelQueries({ queryKey, exact: true });
      queryClient.setQueryData<RolePermissionWorkspace>(queryKey, (detail) =>
        detail ? { ...detail, permissionIds } : detail,
      );
      setDraft(undefined);
      await Promise.all([
        queryClient.invalidateQueries({ queryKey, exact: true }, { throwOnError: true }),
        queryClient.invalidateQueries(
          { queryKey: roleQueryKeys.detail(roleId), exact: true },
          { throwOnError: true },
        ),
        refreshAuthorization(queryClient),
      ]);
    },
  });

  // 后台刷新可能移除草稿中的新增权限。只对完整候选集校验，切换筛选不影响草稿。
  const missingDraftPermission = useMemo(() => {
    if (!selectionDiff.addedIds.length) return false;
    const available = new Set(permissions.map((permission) => permission.id));
    return selectionDiff.addedIds.some((id) => !available.has(id));
  }, [permissions, selectionDiff.addedIds]);
  const conflict =
    missingDraftPermission ||
    isAssignmentConflict(mutation.error) ||
    (dirty && defaultRole !== workspace.data?.defaultRole);
  const blockingError = getBlockingQueryError(workspace);
  const blocked = conflict || Boolean(blockingError) || mutation.isPending || workspace.isFetching;
  // 确认框打开期间候选也可能重读，旧回调不能提交已失效的草稿。
  const commandBlocked = useRef(blocked);
  useLayoutEffect(() => {
    commandBlocked.current = blocked;
  }, [blocked]);
  const refreshDraft = () =>
    confirmRoleRefresh(confirmOperation, dirty, async () => {
      const result = await workspace.refetch();
      if (!result.isSuccess) return;
      setDraft(undefined);
      mutation.reset();
    });
  const setLocalIds = (permissionIds: string[]) => {
    if (blocked) return;
    const diff = getAssignmentSelectionDiff(initialIds, permissionIds);
    setDraft(
      diff.addedIds.length || diff.removedIds.length
        ? { expectedDefaultRole: defaultRole, expectedPermissionIds: initialIds, permissionIds }
        : undefined,
    );
  };
  const updateVisibleSelection = (selected: boolean) => {
    setLocalIds(replaceAssignmentScope(checkedIds, visibleIds, selected ? visibleIds : []));
  };

  const confirmSave = () => {
    if (blocked || !dirty || !workspace.data || !draft || !billId) return;
    void confirmOperation({
      type: defaultRole || missing.length ? 'warning' : 'normal',
      title: '确认分配权限',
      description: `将为角色“${workspace.data.name}”新增 ${selectionDiff.addedIds.length} 项权限、移除 ${selectionDiff.removedIds.length} 项权限。${defaultRole ? '这是全局默认角色，所有有效任职的普通用户都会继承这些权限。' : ''}${missing.length ? `尚有 ${missing.length} 项关联权限未选，不会自动授予。` : ''}是否保存？`,
      confirmText: '保存',
      cancelText: '取消',
      onConfirm: () => {
        if (commandBlocked.current) return;
        return submitRoleAssignment(() => mutation.mutateAsync({ roleId: billId, ...draft }));
      },
    });
  };

  return (
    <AssignmentPage
      access={{
        prefix: roleAccess.prefix,
        permissions: { save: roleAccess.permissions.assignPermissions },
      }}
      loading={workspace.isLoading}
      saving={mutation.isPending}
      error={blockingError}
      subject={
        workspace.data ? `角色：${workspace.data.number} — ${workspace.data.name}` : undefined
      }
      selectedCount={checkedIds.length}
      totalCount={permissions.length}
      dirty={dirty}
      saveDisabled={!dirty || blocked}
      closeGuard={{ appNumber, tabKey }}
      onRetry={() => {
        if (workspace.isEnabled) void workspace.refetch();
      }}
      onSave={confirmSave}
      onExit={() => useWorkbenchStore.getState().removeContentTab(appNumber, tabKey)}
    >
      {conflict ? (
        <PageNotice
          notice={{
            key: 'assignment-conflict',
            type: 'warning',
            title: missingDraftPermission
              ? '待分配的权限已不在候选列表中，未保存的修改已保留。请刷新核对后重新分配。'
              : '角色权限或默认继承状态已变化，未保存的修改已保留。请刷新核对后重新分配。',
          }}
        />
      ) : defaultRole ? (
        <PageNotice
          notice={{
            key: 'default-role',
            type: 'warning',
            title: '全局默认角色，所有有效任职的普通用户都会继承这些权限。',
          }}
        />
      ) : null}
      {missing.length > 0 && (
        <PageNotice
          notice={{
            key: 'related-permissions',
            title: (
              <>
                本角色还缺少 {missing.length} 项页面关联权限，包括{' '}
                {missing
                  .slice(0, 3)
                  .map((item) => item.name)
                  .join('、')}
                。可由其他角色提供。
                <Button
                  type="link"
                  size="small"
                  disabled={blocked}
                  onClick={() =>
                    void confirmOperation({
                      type: 'normal',
                      title: '联选关联权限',
                      description: (
                        <div className="sm-role-dependency-preview">
                          {missing.map((item) => (
                            <div key={item.id}>
                              {item.name}（{item.number}）
                            </div>
                          ))}
                        </div>
                      ),
                      confirmText: '加入选择',
                      onConfirm: () =>
                        setLocalIds([...checkedIds, ...missing.map((item) => item.id)]),
                    })
                  }
                >
                  联选关联权限
                </Button>
              </>
            ),
          }}
        />
      )}
      <AssignmentSelectionPanel
        title="权限选择"
        keyword={keyword}
        keywordPlaceholder="搜索权限编码/名称/领域/应用/功能"
        onlySelected={onlySelected}
        meta={`${getPermissionAssignmentScopeLabel(permissions, scope)}：当前显示 ${visiblePermissions.length} 项，已选 ${visibleSelectedCount} 项`}
        actions={
          <>
            <Checkbox
              checked={allVisibleSelected}
              indeterminate={visibleSelectedCount > 0 && !allVisibleSelected}
              disabled={blocked || visibleIds.length === 0}
              onChange={(event) => updateVisibleSelection(event.target.checked)}
            >
              全选当前结果
            </Checkbox>
            <Button
              type="link"
              size="small"
              disabled={blocked || visibleSelectedCount === 0}
              onClick={() => updateVisibleSelection(false)}
            >
              清空当前结果
            </Button>
            <Button
              type="link"
              size="small"
              disabled={!workspace.isEnabled || mutation.isPending || workspace.isFetching}
              onClick={refreshDraft}
            >
              刷新核对
            </Button>
          </>
        }
        treePanel={
          <ListTree
            blockNode
            virtual={false}
            treeData={treeData}
            defaultExpandedKeys={['all', ...(treeData[0]?.children?.map((node) => node.key) ?? [])]}
            selectedKeys={[permissionAssignmentScopeKey(scope)]}
            onSelect={(keys) => setScope(parsePermissionAssignmentScope(keys[0] ?? 'all'))}
          />
        }
        onKeywordChange={setKeyword}
        onOnlySelectedChange={setOnlySelected}
      >
        <Table<PermissionListAllVO>
          className="sm-assignment-table"
          rowKey="id"
          size="small"
          sticky
          pagination={false}
          columns={columns}
          dataSource={visiblePermissions}
          scroll={{ x: 'max-content', y: 1 }}
          onRow={(permission) => ({
            onClick: () => {
              const selected = !checkedIdSet.has(permission.id);
              setLocalIds(
                replaceAssignmentScope(
                  checkedIds,
                  [permission.id],
                  selected ? [permission.id] : [],
                ),
              );
            },
          })}
          rowSelection={{
            selectedRowKeys: checkedIds,
            getCheckboxProps: () => ({ disabled: blocked }),
            preserveSelectedRowKeys: true,
            columnWidth: 36,
            onSelect: (permission, selected) => {
              setLocalIds(
                replaceAssignmentScope(
                  checkedIds,
                  [permission.id],
                  selected ? [permission.id] : [],
                ),
              );
            },
            onSelectAll: (selected, _selectedRows, changedRows) => {
              const changedIds = changedRows.map((permission) => permission.id);
              setLocalIds(
                replaceAssignmentScope(checkedIds, changedIds, selected ? changedIds : []),
              );
            },
          }}
        />
      </AssignmentSelectionPanel>
    </AssignmentPage>
  );
};

export default RolePermissionAssignmentPage;
