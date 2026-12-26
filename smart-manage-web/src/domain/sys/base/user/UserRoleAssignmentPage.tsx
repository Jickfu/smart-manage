import { ApiError } from '@/api/ApiError';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useMemo, useState } from 'react';
import { Button, Descriptions, Input, Splitter, Table } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import RefSelector from '@/domain/common/component/RefSelector';
import { AssignmentPage } from '@/domain/common/page/assignment/AssignmentPage';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useWorkbenchStore } from '@/stores/workbench';
import { useUserStore } from '@/stores/user';
import { refreshAuthorization } from '../role/refreshAuthorization';
import { formatOperationTargets } from '@/domain/common/component/formatOperationTargets';
import type { RoleSelectVO } from '@/domain/sys/base/role/types';
import { useRoleRefSelector } from '@/domain/sys/base/role/refSelector/useRoleRefSelector';
import type { PageComponentProps } from '@/domain/common/page/types';
import { userApi } from './api';
import { userAccess } from './permissions';
import { userQueryKeys } from './queryKeys';
import type { UserRoleAssignmentWorkspaceVO, UserRoleOrganizationVO } from './types';
import './UserRoleAssignmentPage.css';
import { PageNotice } from '@/domain/common/component/PageNotice';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';

type RolesByOrgId = Record<string, RoleSelectVO[]>;

interface RoleAssignmentDraft {
  readonly organizations: UserRoleOrganizationVO[];
  readonly assignments: RolesByOrgId;
}

const isAssignmentConflict = (error: unknown) =>
  error instanceof ApiError && error.apiCode === 100409;

const roleColumns: ColumnsType<RoleSelectVO> = [
  {
    ellipsis: true,
    title: '#',
    width: 44,
    align: 'center',
    className: 'sm-assignment-sequence-column',
    render: (_value, _record, index) => index + 1,
  },
  { ellipsis: true, title: '编码', dataIndex: 'number', width: 160 },
  { ellipsis: true, title: '名称', dataIndex: 'name', width: 180 },
  {
    ellipsis: true,
    title: '描述',
    dataIndex: 'description',
    render: (description) => description || '—',
  },
];

const buildRolesByOrgId = (organizations: UserRoleOrganizationVO[]): RolesByOrgId =>
  Object.fromEntries(
    organizations.map((organization) => [organization.org.id, organization.roles]),
  );

const canonicalize = (assignments: RolesByOrgId) =>
  Object.entries(assignments)
    .sort(([leftOrgId], [rightOrgId]) => leftOrgId.localeCompare(rightOrgId))
    .map(([orgId, roles]) => [orgId, roles.map((role) => role.id).sort()] as const);

/** 用户角色分配专用页面。 */
const UserRoleAssignmentPage = ({ appNumber, tabKey, billId, context }: PageComponentProps) => {
  const confirmOperation = useOperationConfirm();
  const queryClient = useQueryClient();
  const [draft, setDraft] = useState<RoleAssignmentDraft | null>(null);
  const [selectedOrgId, setSelectedOrgId] = useState<string | undefined>(context?.orgId);
  const [roleKeyword, setRoleKeyword] = useState('');
  const [selectedRoleIds, setSelectedRoleIds] = useState<string[]>([]);
  const [revision, setRevision] = useState(context?.revision);
  if (revision !== context?.revision) {
    // 从列表或成员反查再次进入时保留整份草稿，只切换定位和当前组织的筛选。
    setRevision(context?.revision);
    setSelectedOrgId(context?.orgId);
    setSelectedRoleIds([]);
    setRoleKeyword('');
  }

  const workspaceQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: userQueryKeys.roleAssignmentWorkspace(billId),
    queryFn: () => userApi.roleAssignmentWorkspace(billId!),
    enabled: Boolean(billId),
  });
  // 首次编辑时一并固定全部任职和原手工授权，避免后台重读后用旧草稿覆盖他人的新权限。
  const organizations = useMemo(
    () => draft?.organizations ?? workspaceQuery.data?.organizations ?? [],
    [draft?.organizations, workspaceQuery.data?.organizations],
  );
  const initialAssignments = useMemo(() => buildRolesByOrgId(organizations), [organizations]);
  const assignments = draft?.assignments ?? initialAssignments;
  const requestedOrgMissing = Boolean(
    selectedOrgId && !organizations.some((item) => item.org.id === selectedOrgId),
  );
  const effectiveOrgId = requestedOrgMissing
    ? undefined
    : (selectedOrgId ??
      organizations.find((item) => item.isPrimary)?.org.id ??
      organizations[0]?.org.id);
  const selectedOrganization = organizations.find((item) => item.org.id === effectiveOrgId);
  const currentRoles = effectiveOrgId ? (assignments[effectiveOrgId] ?? []) : [];
  const currentRoleIds = currentRoles.map((role) => role.id);
  const normalizedRoleKeyword = roleKeyword.trim().toLowerCase();
  const visibleAssignedRoles = currentRoles.filter((role) =>
    !normalizedRoleKeyword
      ? true
      : [role.number, role.name, role.description]
          .filter(Boolean)
          .some((value) => value!.toLowerCase().includes(normalizedRoleKeyword)),
  );
  const roleRefSelector = useRoleRefSelector({
    forUserAssignment: true,
    orgId: effectiveOrgId,
    orgName: selectedOrganization?.org.name,
    excludedIds: currentRoleIds,
  });
  const mutation = useCommandMutation({
    mutationFn: (submitted: RoleAssignmentDraft) =>
      userApi.saveRoleAssignment({
        userId: billId!,
        assignments: submitted.organizations.map((organization) => ({
          orgId: organization.org.id,
          expectedRoleIds: organization.roles.map((role) => role.id),
          roleIds: submitted.assignments[organization.org.id]!.map((role) => role.id),
        })),
      }),
    successMessage: '角色分配成功',
    onSuccess: async (_result, submitted) => {
      const queryKey = userQueryKeys.roleAssignmentWorkspace(billId);
      // 角色按所有任职整批替换。重读失败时也必须以已提交结果为基线，不能恢复撤销的角色。
      await queryClient.cancelQueries({ queryKey, exact: true });
      const saved = submitted.organizations.map((organization) => ({
        ...organization,
        roles: submitted.assignments[organization.org.id]!,
      }));
      queryClient.setQueryData<UserRoleAssignmentWorkspaceVO>(queryKey, (workspace) =>
        workspace ? { ...workspace, organizations: saved } : workspace,
      );
      setDraft(null);
      setSelectedRoleIds([]);
      await Promise.all([
        queryClient.invalidateQueries({ queryKey, exact: true }, { throwOnError: true }),
        refreshAuthorization(queryClient, billId === useUserStore.getState().userInfo?.id),
      ]);
    },
  });
  const conflict = isAssignmentConflict(mutation.error);
  const editingBlocked = conflict || mutation.isPending || workspaceQuery.isFetching;

  const updateCurrentRoles = (nextRoles: RoleSelectVO[]) => {
    if (!effectiveOrgId) return;
    const next = { ...assignments, [effectiveOrgId]: nextRoles };
    const changed =
      JSON.stringify(canonicalize(next)) !== JSON.stringify(canonicalize(initialAssignments));
    setDraft(changed ? { organizations, assignments: next } : null);
    setSelectedRoleIds([]);
  };

  const refreshAssignments = async () => {
    const result = await workspaceQuery.refetch();
    // 只有成功取得新的授权基线，才能放弃已确认丢弃的本地修改。
    if (!result.isSuccess) return;
    setDraft(null);
    setSelectedRoleIds([]);
    setRoleKeyword('');
    mutation.reset();
  };

  const confirmRefresh = () => {
    if (!draft) return void refreshAssignments();
    void confirmOperation({
      type: 'warning',
      title: '刷新核对角色分配',
      description: '刷新成功后将放弃所有组织中未保存的修改，重新读取当前任职和手工角色。是否继续？',
      confirmText: '放弃修改并刷新',
      cancelText: '保留修改',
      onConfirm: refreshAssignments,
    });
  };

  const addSelectedRoles = (value: Record<string, unknown> | Record<string, unknown>[] | null) => {
    if (!Array.isArray(value)) return;
    updateCurrentRoles([...currentRoles, ...(value as unknown as RoleSelectVO[])]);
  };

  const deleteSelectedRoles = () => {
    if (selectedRoleIds.length === 0 || !selectedOrganization) return;
    void confirmOperation({
      type: 'delete',
      title: '确认删除角色',
      description: `将从组织“${selectedOrganization.org.name}”移除 ${selectedRoleIds.length} 个角色，是否继续？`,
      confirmText: '删除',
      cancelText: '取消',
      onConfirm: () =>
        updateCurrentRoles(currentRoles.filter((role) => !selectedRoleIds.includes(role.id))),
    });
  };

  const confirmSave = () => {
    if (!draft || editingBlocked || !workspaceQuery.data) return;
    const changes: string[] = [];
    for (const organization of organizations) {
      const orgId = organization.org.id;
      const initialIds = new Set((initialAssignments[orgId] ?? []).map((role) => role.id));
      const nextIds = new Set((assignments[orgId] ?? []).map((role) => role.id));
      const added = [...nextIds].filter((id) => !initialIds.has(id)).length;
      const removed = [...initialIds].filter((id) => !nextIds.has(id)).length;
      if (added || removed) {
        changes.push(
          `${organization.orgNamePath || organization.org.name} 新增 ${added}、移除 ${removed}`,
        );
      }
    }
    void confirmOperation({
      type: 'normal',
      title: '确认保存角色分配',
      description: `将修改用户“${workspaceQuery.data.name}”在以下组织的手工角色，是否保存？\n${formatOperationTargets(changes)}`,
      confirmText: '保存',
      cancelText: '取消',
      onConfirm: async () => {
        try {
          await mutation.mutateAsync(draft);
        } catch (error) {
          // 冲突后关闭旧确认框，回到草稿核对，禁止在弹框中反复提交已失效的基线。
          if (!isAssignmentConflict(error)) throw error;
        }
      },
    });
  };

  const organizationColumns: ColumnsType<UserRoleOrganizationVO> = [
    { ellipsis: true, title: '编码', dataIndex: ['org', 'number'], width: 130 },
    {
      ellipsis: true,
      title: '组织',
      dataIndex: ['org', 'name'],
      render: (name, organization) => (
        <span>
          {name}
          {organization.isPrimary && <span className="sm-user-role-primary-badge">主职</span>}
          {organization.archived ? '（封存）' : organization.enabled === false ? '（停用）' : null}
        </span>
      ),
    },
    {
      ellipsis: true,
      title: '职位',
      dataIndex: 'position',
      width: 150,
      render: (position) => position || '—',
    },
    {
      ellipsis: true,
      title: '手工角色数',
      width: 100,
      align: 'right',
      render: (_value, organization) => {
        const orgId = organization.org.id;
        const roles = assignments[orgId] ?? [];
        const original = new Set(organization.roles.map((role) => role.id));
        const added = roles.filter((role) => !original.has(role.id)).length;
        const removed = original.size + added - roles.length;
        return added || removed ? `${roles.length} (+${added}/-${removed})` : roles.length;
      },
    },
  ];

  return (
    <AssignmentPage
      access={{
        prefix: userAccess.prefix,
        permissions: { save: userAccess.permissions.assignRoles },
      }}
      loading={workspaceQuery.isLoading}
      saving={mutation.isPending}
      error={getBlockingQueryError(workspaceQuery) as Error | null}
      dirty={Boolean(draft)}
      saveDisabled={!draft || editingBlocked}
      closeGuard={{ appNumber, tabKey }}
      onRetry={() => void workspaceQuery.refetch()}
      onSave={confirmSave}
      onExit={() => useWorkbenchStore.getState().removeContentTab(appNumber, tabKey)}
    >
      {workspaceQuery.data && (
        <div className="sm-user-role-workspace">
          <Descriptions
            className="sm-user-role-summary"
            size="small"
            column={3}
            items={[
              { key: 'name', label: '姓名', children: workspaceQuery.data.name },
              { key: 'username', label: '账号', children: workspaceQuery.data.username },
              { key: 'number', label: '工号', children: workspaceQuery.data.number },
            ]}
          />
          {conflict && (
            <PageNotice
              notice={{
                key: 'assignment-conflict',
                type: 'warning',
                title: '任职或手工角色已变化，未保存的修改已保留。请刷新核对后重新分配。',
              }}
            />
          )}
          {requestedOrgMissing && (
            <PageNotice
              notice={{
                key: 'missing-assignment',
                type: 'warning',
                title: '当前分配记录未包含指定任职，请刷新核对或选择其他组织。',
              }}
            />
          )}
          {(selectedOrganization?.archived || selectedOrganization?.enabled === false) && (
            <PageNotice
              notice={{
                key: 'inactive-assignment',
                type: 'warning',
                title:
                  '该组织已停用或封存，当前授权暂不生效。恢复组织后将按保留的手工角色和默认角色生效。',
              }}
            />
          )}
          <PageNotice
            notice={{
              key: 'inherited-default-role',
              title: workspaceQuery.data.defaultRole
                ? `默认继承：${workspaceQuery.data.defaultRole.number} — ${workspaceQuery.data.defaultRole.name}。由系统默认角色统一管理，在有效任职组织下生效。下方仅维护手工分配；移除同名手工角色后仍保留默认继承权限。`
                : workspaceQuery.data.username === 'administrator'
                  ? '管理员按独立身份规则拥有全部权限，不依赖默认角色。'
                  : '当前未设置默认角色，下方维护手工分配的角色。',
            }}
          />
          <Splitter className="sm-user-role-split">
            <Splitter.Panel defaultSize="46%" min="36%" max="60%">
              <section className="sm-user-role-panel">
                <div className="sm-user-role-panel-header">
                  <h2>任职组织</h2>
                  <div className="sm-user-role-actions">
                    <span>共 {organizations.length} 个</span>
                    <Button
                      loading={workspaceQuery.isFetching}
                      disabled={mutation.isPending}
                      onClick={confirmRefresh}
                    >
                      刷新核对
                    </Button>
                  </div>
                </div>
                <div className="sm-user-role-table-body">
                  <Table<UserRoleOrganizationVO>
                    className="sm-user-role-organization-table"
                    rowKey={(organization) => organization.org.id}
                    size="small"
                    sticky
                    pagination={false}
                    columns={organizationColumns}
                    dataSource={organizations}
                    scroll={{ x: 'max-content', y: 1 }}
                    rowClassName={(organization) =>
                      organization.org.id === effectiveOrgId ? 'sm-user-role-selected-row' : ''
                    }
                    onRow={(organization) => ({
                      title: organization.orgNamePath,
                      onClick: () => {
                        setSelectedOrgId(organization.org.id);
                        setSelectedRoleIds([]);
                        setRoleKeyword('');
                      },
                    })}
                  />
                </div>
              </section>
            </Splitter.Panel>
            <Splitter.Panel>
              <section className="sm-user-role-panel">
                <div className="sm-user-role-panel-header sm-user-role-role-header">
                  <div>
                    <h2>{selectedOrganization?.org.name ?? '已分配角色'}</h2>
                    <span>{selectedOrganization?.orgNamePath}</span>
                  </div>
                  <div className="sm-user-role-actions">
                    <Input.Search
                      allowClear
                      value={roleKeyword}
                      placeholder="搜索角色编码/名称/描述"
                      onChange={(event) => {
                        setRoleKeyword(event.target.value);
                        setSelectedRoleIds([]);
                      }}
                    />
                    <RefSelector
                      {...roleRefSelector}
                      value={null}
                      onChange={addSelectedRoles}
                      disabled={!effectiveOrgId || editingBlocked}
                      trigger={
                        <Button type="primary" disabled={!effectiveOrgId || editingBlocked}>
                          增加
                        </Button>
                      }
                    />
                    <Button
                      danger
                      disabled={editingBlocked || selectedRoleIds.length === 0}
                      onClick={deleteSelectedRoles}
                    >
                      删除
                    </Button>
                  </div>
                </div>
                <div className="sm-user-role-table-body">
                  <Table<RoleSelectVO>
                    className="sm-assignment-table"
                    rowKey="id"
                    size="small"
                    sticky
                    pagination={false}
                    columns={roleColumns}
                    dataSource={visibleAssignedRoles}
                    scroll={{ x: 'max-content', y: 1 }}
                    rowSelection={{
                      selectedRowKeys: selectedRoleIds,
                      columnWidth: 36,
                      onChange: (keys) => setSelectedRoleIds(keys.map(String)),
                    }}
                  />
                </div>
              </section>
            </Splitter.Panel>
          </Splitter>
        </div>
      )}
    </AssignmentPage>
  );
};

export default UserRoleAssignmentPage;
