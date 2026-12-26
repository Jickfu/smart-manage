import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { formatOperationTargets } from '@/domain/common/component/formatOperationTargets';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useCallback, useMemo, useState } from 'react';
import { Button, Checkbox, Form, Input, Space, Tag, Typography } from 'antd';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import CheckOutlined from '@ant-design/icons/CheckOutlined';
import type { DataNode } from 'antd/es/tree';
import type { ColumnsType } from 'antd/es/table';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { sm2 } from 'sm-crypto';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import ListPage from '@/domain/common/page/list/ListPage';
import ListTreePanel from '@/domain/common/page/list/ListTreePanel';
import ListTree from '@/domain/common/page/list/ListTree';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { useEnabledMutation } from '@/domain/common/page/command/useEnabledMutation';
import { useUserDeleteMutation } from './useUserDeleteMutation';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import { EXPORT_LIMIT, getExportLimitNotice } from '@/domain/common/dataExchange/exportLimit';
import { useWorkbenchStore } from '@/stores/workbench';
import { openUserRoleAssignment } from './openUserRoleAssignment';
import UserEffectivePermissionModal from './UserEffectivePermissionModal';
import type { PageComponentProps } from '@/domain/common/page/types';
import { OperationType } from '@/domain/common/page/types';
import { orgApi } from '@/domain/sys/base/org/api';
import { orgQueryKeys } from '@/domain/sys/base/org/queryKeys';
import type { OrgTreeNode } from '@/domain/sys/base/org/types';
import { userApi } from './api';
import { userQueryKeys } from './queryKeys';
import { UNASSIGNED_KEY, userOrgScope } from './userOrgScope';
import type { UserAssignmentVO, UserListVO } from './types';
import { userAccess } from './permissions';
import { UserAvatar } from './UserAvatar';
import AppModal from '@/domain/common/component/AppModal';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import './UserListPage.css';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';
import { serializeListFilters } from '@/domain/common/page/list/listQuery';
import UserImportModal from './UserImportModal';
import { DataExchangeActions } from '@/domain/common/dataExchange/DataExchangeActions';
import { useArtifactExport } from '@/domain/common/dataExchange/useArtifactExport';

const columnFeatures: ListColumnFeatures = {
  name: { label: '姓名', filter: { type: 'string' }, sorter: true },
  number: { label: '工号', filter: { type: 'string' }, sorter: true },
  username: { label: '用户名', filter: { type: 'string' }, sorter: true },
  enabled: {
    label: '账号状态',
    filter: {
      type: 'boolean',
      options: [
        { label: '可用', value: true },
        { label: '禁用', value: false },
      ],
    },
    sorter: true,
  },
};

const USER_EDIT_KEY = 'sys/base/user/edit';

interface TemporaryLoginFormValues {
  reason: string;
  administratorPassword?: string;
}

const toTreeNode = (node: OrgTreeNode): DataNode => ({
  key: node.id,
  title: node.archived ? node.name + '（已封存）' : node.name,
  children: node.children.map(toTreeNode),
});

const containsOrganization = (nodes: OrgTreeNode[], id: string): boolean =>
  nodes.some((node) => node.id === id || containsOrganization(node.children, id));

const filterTree = (nodes: OrgTreeNode[], keyword: string): OrgTreeNode[] => {
  const normalized = keyword.trim().toLowerCase();
  if (!normalized) return nodes;
  return nodes.flatMap((node) => {
    const children = filterTree(node.children, normalized);
    const matches =
      node.name.toLowerCase().includes(normalized) ||
      node.number.toLowerCase().includes(normalized);
    return matches || children.length ? [{ ...node, children }] : [];
  });
};

const AssignmentCells = ({
  assignments,
  render,
}: {
  assignments: UserAssignmentVO[];
  render: (assignment: UserAssignmentVO) => React.ReactNode;
}) => (
  <div className="sm-user-assignment-cells">
    {assignments.map((assignment) => (
      <div key={assignment.id ?? assignment.org.id} className="sm-user-assignment-cell">
        {render(assignment)}
      </div>
    ))}
  </div>
);

const UserListPage = (props: PageComponentProps) => {
  const feedback = useOperationFeedback();
  const isAdministrator = useUserStore(selectIsAdministrator);
  const currentUserId = useUserStore((state) => state.userInfo?.id);
  const queryClient = useQueryClient();
  const [permissionTarget, setPermissionTarget] = useState<{ userId: string; orgId?: string }>();
  const { can } = usePermissionAccess(userAccess.prefix);
  const canViewDetail = can(userAccess.permissions.detail);
  const [showArchived, setShowArchived] = useState(false);
  const [importOpen, setImportOpen] = useState(false);
  const confirmOperation = useOperationConfirm();
  const [selectedTreeKey, setSelectedTreeKey] = useState<string>();
  const [treeKeyword, setTreeKeyword] = useState('');
  const [includeDescendants, setIncludeDescendants] = useState(true);
  const [resetPassword, setResetPassword] = useState<string>();
  const [resetUsername, setResetUsername] = useState('');
  const [temporaryLoginOpen, setTemporaryLoginOpen] = useState(false);
  const [temporaryLoginSafe, setTemporaryLoginSafe] = useState(false);
  const [temporaryLoginUser, setTemporaryLoginUser] = useState<UserListVO>();
  const [temporaryLoginCredential, setTemporaryLoginCredential] = useState<string>();
  const [temporaryLoginExpiresAt, setTemporaryLoginExpiresAt] = useState('');
  const [temporaryLoginForm] = Form.useForm<TemporaryLoginFormValues>();
  const treeQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: orgQueryKeys.tree(showArchived),
    queryFn: () => orgApi.tree(showArchived),
  });
  // 空树仍有“未分配部门”。树未就绪时不能省略组织条件发起全量查询或导出。
  const treeError = getBlockingQueryError(treeQuery);
  const scopeReady = treeQuery.data !== undefined && !treeError;
  const effectiveTreeKey =
    selectedTreeKey &&
    (selectedTreeKey === UNASSIGNED_KEY ||
      containsOrganization(treeQuery.data ?? [], selectedTreeKey))
      ? selectedTreeKey
      : (treeQuery.data?.[0]?.id ?? UNASSIGNED_KEY);
  const unassigned = effectiveTreeKey === UNASSIGNED_KEY;
  const scope = userOrgScope(effectiveTreeKey, includeDescendants);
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
    enabled: scopeReady,
    queryKey: userQueryKeys.list(scope),
    queryFn: (params) => userApi.listPage({ ...params, ...scope }),
  });
  const {
    selectedRowKeys,
    setSelectedRowKeys,
    selectedRecords,
    retainFailed,
    singleSelectedRecord: selectedUser,
  } = useListSelection(records, selectionScope);
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const openAddNewTab = useWorkbenchStore((state) => state.openAddNewTab);
  const selectedOrganization =
    selectedUser?.assignments.find(
      (assignment) => !unassigned && assignment.org.id === effectiveTreeKey,
    ) ??
    selectedUser?.assignments.find((assignment) => assignment.isPrimary) ??
    selectedUser?.assignments[0];
  const refreshUsers = async () => {
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: userQueryKeys.all }, { throwOnError: true }),
      queryClient.invalidateQueries({ queryKey: ['authorization-query'] }, { throwOnError: true }),
    ]);
  };
  const deleteMutation = useUserDeleteMutation(retainFailed);
  const enabledMutation = useEnabledMutation(userApi.setEnabled, async () => {
    setSelectedRowKeys([]);
    await refreshUsers();
  });
  const exportNotice =
    scopeReady && isAdministrator && can(userAccess.permissions.export)
      ? getExportLimitNotice(selectedRowKeys.length, total)
      : undefined;
  const exportMutation = useArtifactExport(userApi.export, '用户导出完成');
  const resetPasswordMutation = useCommandMutation({
    mutationFn: (id: string) => userApi.resetPassword(id),
    onSuccess: (result) => setResetPassword(result.password),
  });
  const checkTemporaryLogin = useCommandMutation({
    mutationFn: userApi.temporaryLoginSafe,
  });
  const temporaryLoginMutation = useCommandMutation({
    mutationFn: async (values: TemporaryLoginFormValues) => {
      if (!temporaryLoginUser) throw new Error('未选择目标用户');
      if (!temporaryLoginSafe) {
        const publicKey = await userApi.temporaryLoginPublicKey();
        const encryptedPassword = sm2.doEncrypt(values.administratorPassword ?? '', publicKey, 1);
        await userApi.openTemporaryLoginSafe(encryptedPassword);
      }
      return userApi.createTemporaryLoginGrant(temporaryLoginUser.id, values.reason);
    },
    onSuccess: (result) => {
      setTemporaryLoginOpen(false);
      setTemporaryLoginCredential(result.credential);
      setTemporaryLoginExpiresAt(result.expiresAt);
      temporaryLoginForm.resetFields();
    },
  });
  const handleOpenEdit = useCallback(
    (id: string) => {
      openBillTab(props.appNumber, USER_EDIT_KEY, id, OperationType.EDIT);
    },
    [openBillTab, props.appNumber],
  );

  const columns = useMemo<ColumnsType<UserListVO>>(
    () => [
      {
        // 头像为非文本控件，保留其完整展示。
        ellipsis: false,
        key: 'avatar',
        title: '头像',
        dataIndex: 'avatar',
        width: 58,
        render: (src, record) => (
          <UserAvatar
            src={src}
            name={record.name}
            number={record.number}
            username={record.username}
          />
        ),
      },
      {
        ellipsis: true,
        key: 'name',
        title: '姓名',
        dataIndex: 'name',
        width: 150,
        render: (text, record) =>
          canViewDetail ? (
            <button
              type="button"
              className="sm-table-link"
              onClick={() => handleOpenEdit(record.id)}
            >
              {text}
            </button>
          ) : (
            text
          ),
      },
      { ellipsis: true, key: 'number', title: '工号', dataIndex: 'number', width: 120 },
      {
        ellipsis: true,
        key: 'username',
        title: '用户名',
        dataIndex: 'username',
        width: 140,
      },
      {
        // 多岗位需要逐项对应展示，保留业务分行，不对整列截断。
        ellipsis: false,
        title: '部门',
        key: 'orgName',
        width: 150,
        render: (_, record) => (
          <AssignmentCells
            assignments={record.assignments}
            render={(assignment) => assignment.org.name}
          />
        ),
      },
      {
        // 多岗位需要逐项对应展示，保留业务分行，不对整列截断。
        ellipsis: false,
        title: '部门长名称',
        key: 'orgNamePath',
        render: (_, record) => (
          <AssignmentCells
            assignments={record.assignments}
            render={(assignment) => assignment.orgNamePath}
          />
        ),
      },
      {
        // 多岗位需要逐项对应展示，保留业务分行，不对整列截断。
        ellipsis: false,
        title: '职位',
        key: 'position',
        width: 140,
        render: (_, record) => (
          <AssignmentCells
            assignments={record.assignments}
            render={(assignment) => assignment.position}
          />
        ),
      },
      {
        // 多岗位需要逐项对应展示，保留业务分行，不对整列截断。
        ellipsis: false,
        title: '负责人',
        key: 'isOrgLeader',
        width: 76,
        align: 'center',
        render: (_, record) => (
          <AssignmentCells
            assignments={record.assignments}
            render={(assignment) =>
              assignment.isOrgLeader ? (
                <CheckOutlined className="sm-user-assignment-check" title="部门负责人" />
              ) : null
            }
          />
        ),
      },
      {
        // 多岗位需要逐项对应展示，保留业务分行，不对整列截断。
        ellipsis: false,
        title: '主职',
        key: 'isPrimary',
        width: 64,
        align: 'center',
        render: (_, record) => (
          <AssignmentCells
            assignments={record.assignments}
            render={(assignment) =>
              assignment.isPrimary ? (
                <CheckOutlined className="sm-user-assignment-check" title="主职" />
              ) : null
            }
          />
        ),
      },
      {
        ellipsis: true,
        key: 'enabled',
        title: '账号状态',
        dataIndex: 'enabled',
        width: 100,
        render: (value) => (value ? <Tag color="green">可用</Tag> : <Tag>禁用</Tag>),
      },
    ],
    [canViewDetail, handleOpenEdit],
  );

  const treePanel = (
    <ListTreePanel
      header={
        <Input.Search
          placeholder="搜索组织"
          allowClear
          onChange={(event) => setTreeKeyword(event.target.value)}
        />
      }
      footer={
        <Space size="small">
          <Checkbox
            disabled={unassigned}
            checked={!unassigned && includeDescendants}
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
              resetPage();
              setSelectedRowKeys([]);
            }}
          >
            显示封存
          </Checkbox>
        </Space>
      }
    >
      <ListTree
        virtual={false}
        blockNode
        defaultExpandAll
        selectedKeys={effectiveTreeKey ? [effectiveTreeKey] : []}
        treeData={[
          ...filterTree(treeQuery.data ?? [], treeKeyword).map(toTreeNode),
          ...('未分配部门'.includes(treeKeyword.trim())
            ? [{ key: UNASSIGNED_KEY, title: '未分配部门' }]
            : []),
        ]}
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
      <ListPage<UserListVO>
        {...props}
        title="用户"
        access={userAccess}
        treePanel={treePanel}
        tableNotice={exportNotice}
        columnSettingsKey={props.componentKey}
        loading={query.isLoading || treeQuery.isLoading}
        error={treeError ?? (scopeReady ? getBlockingQueryError(query) : null)}
        onRetry={() => (scopeReady ? query.refetch() : treeQuery.refetch())}
        total={total}
        pageNum={pageNum}
        pageSize={pageSize}
        quickSearchPlaceholder="搜索姓名/工号/用户名"
        filterSummary={keyword ? `关键字：${keyword}` : undefined}
        onAddNew={() => openAddNewTab(props.appNumber, USER_EDIT_KEY)}
        onDelete={() => {
          if (selectedRowKeys.length === 0) return;
          const commandIds = selectedRowKeys.map(String);
          const targets = selectedRecords.map((record) => record.username);
          void confirmOperation({
            type: 'delete',
            title: '确认删除',
            description: `将删除以下用户，是否继续？\n${formatOperationTargets(targets)}`,
            confirmText: '删除',
            onConfirm: () => deleteMutation.mutateAsync(commandIds),
          });
        }}
        onEnable={() => enabledMutation.mutate({ ids: selectedRowKeys.map(String), enabled: true })}
        onDisable={() =>
          enabledMutation.mutate({ ids: selectedRowKeys.map(String), enabled: false })
        }
        enabledCommandLoading={enabledMutation.isPending}
        toolbarActions={[
          { builtin: 'add' },
          { builtin: 'enable' },
          { builtin: 'disable' },
          { builtin: 'refresh' },
          {
            key: 'resetPassword',
            label: '重置密码',
            permission: userAccess.permissions.resetPassword,
            disabled:
              !selectedUser || (selectedUser.username === 'administrator' && !isAdministrator),
            loading: resetPasswordMutation.isPending,
            onClick: () => {
              if (!selectedUser) return;
              // 随机重置会立即撤销本人的会话，轮询可能在新密码复制前将页面重定向。
              if (selectedUser.id === currentUserId) {
                feedback.warning('请点击右上角头像，在「个人设置」中选择「修改密码」');
                return;
              }
              void confirmOperation({
                type: 'destructive',
                title: '确认重置密码',
                description: `确定重置用户“${selectedUser.username}”的密码吗？`,
                confirmText: '重置密码',
                onConfirm: async () => {
                  setResetUsername(selectedUser.username);
                  await resetPasswordMutation.mutateAsync(selectedUser.id);
                },
              });
            },
          },
          ...(isAdministrator
            ? [
                {
                  key: 'temporaryLogin',
                  label: '生成代登录密码',
                  permission: userAccess.permissions.temporaryLogin,
                  disabled:
                    !selectedUser ||
                    selectedUser.username === 'administrator' ||
                    checkTemporaryLogin.isPending,
                  loading: checkTemporaryLogin.isPending || temporaryLoginMutation.isPending,
                  onClick: () => {
                    if (!selectedUser || checkTemporaryLogin.isPending) return;
                    // 将校验结果绑定到点击时的用户，选择变化不影响目标。
                    checkTemporaryLogin.mutate(undefined, {
                      onSuccess: (safe) => {
                        setTemporaryLoginSafe(safe);
                        setTemporaryLoginUser(selectedUser);
                        setTemporaryLoginOpen(true);
                      },
                    });
                  },
                },
              ]
            : []),
          {
            key: 'assignRoles',
            label: '分配角色',
            permission: userAccess.permissions.assignRoles,
            disabled: selectedRowKeys.length !== 1 || !selectedUser?.assignments.length,
            onClick: () => {
              if (!selectedUser || !selectedOrganization) return;
              openUserRoleAssignment(props.appNumber, selectedUser.id, selectedOrganization.org.id);
            },
          },
          {
            key: 'effectivePermissions',
            label: '查看权限',
            permission: userAccess.permissions.effectivePermissions,
            disabled: !selectedUser,
            onClick: () => {
              if (selectedUser)
                setPermissionTarget({
                  userId: selectedUser.id,
                  orgId: selectedOrganization?.org.id,
                });
            },
          },
          { builtin: 'delete' },
        ]}
        toolbarExtra={
          scopeReady &&
          isAdministrator && (
            <DataExchangeActions
              permissionPrefix={userAccess.prefix}
              importPermission={userAccess.permissions.import}
              exportPermission={userAccess.permissions.export}
              exporting={exportMutation.isPending}
              onRetryDownload={exportMutation.retryDownload}
              exportDisabled={Boolean(exportNotice)}
              onImport={() => setImportOpen(true)}
              onExport={(layout) =>
                exportMutation.mutate({
                  pageNum: 1,
                  pageSize: EXPORT_LIMIT,
                  keyword: keyword || undefined,
                  ...scope,
                  filters: serializeListFilters(columnQueryProps.columnFilters),
                  sortField: columnQueryProps.columnSort?.field,
                  sortOrder: columnQueryProps.columnSort?.order,
                  ids: selectedRowKeys.length ? selectedRowKeys.map(String) : undefined,
                  layout,
                })
              }
            />
          )
        }
        onRefresh={onRefresh}
        onQuickSearch={onSearch}
        onPageChange={onPageChange}
        rowKey="id"
        columns={columns}
        expandedFilterFields={['enabled']}
        columnFeatures={columnFeatures}
        {...columnQueryProps}
        dataSource={records}
        selectMode="checkbox"
        selectedRowKeys={selectedRowKeys}
        onSelectChange={setSelectedRowKeys}
      />
      {permissionTarget && (
        <UserEffectivePermissionModal
          {...permissionTarget}
          onClose={() => setPermissionTarget(undefined)}
        />
      )}
      <UserImportModal
        open={importOpen}
        onCancel={() => setImportOpen(false)}
        onImported={refreshUsers}
      />
      <AppModal
        bodyMode="natural"
        title="密码重置成功"
        open={Boolean(resetPassword)}
        onCancel={() => setResetPassword(undefined)}
        footer={
          <Button
            type="primary"
            onClick={async () => {
              if (resetPassword) {
                await navigator.clipboard.writeText(resetPassword);
                feedback.success('新密码已复制');
              }
            }}
          >
            复制密码
          </Button>
        }
      >
        <Space orientation="vertical" className="sm-user-reset-password-content">
          <Typography.Text>用户“{resetUsername}”下次登录时必须修改密码。</Typography.Text>
          <Input value={resetPassword} readOnly />
        </Space>
      </AppModal>
      <AppModal
        title={`生成“${temporaryLoginUser?.username ?? ''}”的代登录密码`}
        open={temporaryLoginOpen}
        width={520}
        bodyMode="natural"
        closeDisabled={temporaryLoginMutation.isPending}
        onCancel={() => {
          setTemporaryLoginOpen(false);
          temporaryLoginForm.resetFields();
        }}
        footer={
          <>
            <Button
              onClick={() => {
                setTemporaryLoginOpen(false);
                temporaryLoginForm.resetFields();
              }}
              disabled={temporaryLoginMutation.isPending}
            >
              取消
            </Button>
            <Button
              type="primary"
              loading={temporaryLoginMutation.isPending}
              onClick={() => temporaryLoginForm.submit()}
            >
              生成
            </Button>
          </>
        }
      >
        <Form
          form={temporaryLoginForm}
          layout="vertical"
          className="sm-edit-form sm-user-temporary-login-form"
          onFinish={(values) => temporaryLoginMutation.mutate(values)}
        >
          <FormFieldGrid maxColumns={1}>
            <FormFieldCell>
              <Form.Item
                className="sm-edit-field-content"
                name="reason"
                label="代登录原因"
                rules={[
                  { required: true, whitespace: true, message: '请输入代登录原因' },
                  { max: 500, message: '代登录原因不能超过500个字符' },
                ]}
              >
                <Input.TextArea variant="underlined" rows={3} maxLength={500} showCount />
              </Form.Item>
            </FormFieldCell>
            {!temporaryLoginSafe && (
              <FormFieldCell>
                <Form.Item
                  className="sm-edit-field-content"
                  name="administratorPassword"
                  label="administrator 密码"
                  tooltip="验证通过后5分钟内再次生成无需重复输入。"
                  rules={[{ required: true, message: '请输入 administrator 密码' }]}
                >
                  <Input.Password variant="underlined" autoComplete="current-password" />
                </Form.Item>
              </FormFieldCell>
            )}
          </FormFieldGrid>
        </Form>
      </AppModal>
      <AppModal
        bodyMode="natural"
        title="代登录密码生成成功"
        open={Boolean(temporaryLoginCredential)}
        onCancel={() => setTemporaryLoginCredential(undefined)}
        footer={null}
      >
        <Space orientation="vertical" className="sm-user-reset-password-content">
          <Typography.Text>
            请在 {temporaryLoginExpiresAt}{' '}
            前，于无痕窗口使用目标用户名和下方密码登录。密码仅展示一次且成功登录后立即失效。
          </Typography.Text>
          <Input
            value={temporaryLoginCredential}
            readOnly
            suffix={
              <Typography.Text
                copyable={{
                  text: temporaryLoginCredential ?? '',
                  tooltips: ['复制', '复制成功'],
                }}
              />
            }
          />
        </Space>
      </AppModal>
    </>
  );
};

export default UserListPage;
