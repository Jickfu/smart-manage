import { queryOrgOptions } from '../org/refSelector/queryOrgOptions';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useMemo, useRef, useState } from 'react';
import type { Key } from 'react';
import { Form, Input, Select } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { orgQueryKeys } from '../org/queryKeys';
import { orgApi } from '@/domain/sys/base/org/api';
import type { OrgOptionVO } from '@/domain/sys/base/org/types';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { AssignmentPage } from '@/domain/common/page/assignment/AssignmentPage';
import { EditSectionCollapse } from '@/domain/common/page/edit/EditSectionCollapse';
import { EditSectionActionButton } from '@/domain/common/page/edit/EditSectionActionButton';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import {
  EditableDetailTable,
  RequiredDetailColumnTitle,
} from '@/domain/common/component/EditableDetailTable';
import RefSelector from '@/domain/common/component/RefSelector';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useWorkbenchStore } from '@/stores/workbench';
import type { PageComponentProps } from '@/domain/common/page/types';
import type { RoleDataScopeRule, RoleDataScopeWorkspace } from './types';
import { roleApi } from './api';
import { dataScopeActionLabel } from './dataScopeLabels';
import { roleQueryKeys } from './queryKeys';
import { roleAccess } from './permissions';
import {
  confirmRoleRefresh,
  isAssignmentConflict,
  submitRoleAssignment,
} from './assignmentRecovery';
import { isDataScopeAssignmentDirty } from './dataScopeAssignment';
import {
  createDataScopeRuleDraft,
  projectDataScopeRules,
  resolveDataScopeOrganizations,
  isRetiredRule,
  validateDataScopeRules,
} from './dataScopeRuleEditor';
import type {
  DataScopeOrgRecord,
  DataScopeRuleDraft,
  DataScopeRuleError,
} from './dataScopeRuleEditor';
import './RoleDataScopeAssignmentPage.css';

const scopeOptions = [
  { label: '全部数据', value: 'ALL' },
  { label: '本组织及下级', value: 'ORG_AND_CHILDREN' },
  { label: '本组织', value: 'ORG' },
  { label: '本人相关', value: 'SELF' },
  { label: '自定义组织', value: 'CUSTOM_ORGS' },
];
interface EditorProps extends PageComponentProps {
  workspace: RoleDataScopeWorkspace;
  organizations: OrgOptionVO[];
  refresh: () => Promise<RoleDataScopeWorkspace | undefined>;
  loading: boolean;
  error: Error | null;
  onRetry: () => void;
}
const assignmentAccess = {
  prefix: roleAccess.prefix,
  permissions: { save: roleAccess.permissions.assignDataScopes },
};

const DataScopeEditor = ({
  appNumber,
  tabKey,
  workspace: latest,
  organizations,
  refresh,
  loading,
  error,
  onRetry,
}: EditorProps) => {
  const queryClient = useQueryClient();
  const confirmOperation = useOperationConfirm();
  const feedback = useOperationFeedback();
  // 范围与资料共用角色版本。外部刷新不能替换正在编辑的内容或升级其提交版本。
  const [workspace, setWorkspace] = useState(latest);
  const [defaultScope, setDefaultScope] = useState<RoleDataScopeWorkspace['defaultDataScope']>(
    workspace.defaultDataScope,
  );
  const [drafts, setDrafts] = useState(() => workspace.rules.map(createDataScopeRuleDraft));
  const [selectedRowKeys, setSelectedRowKeys] = useState<Key[]>([]);
  const [validationAttempted, setValidationAttempted] = useState(false);
  const tableRef = useRef<HTMLDivElement>(null);
  const rules = useMemo(() => projectDataScopeRules(drafts), [drafts]);
  const dirty = isDataScopeAssignmentDirty(workspace, { defaultDataScope: defaultScope, rules });
  const resetWorkspace = (next: RoleDataScopeWorkspace) => {
    setWorkspace(next);
    setDefaultScope(next.defaultDataScope);
    setDrafts(next.rules.map(createDataScopeRuleDraft));
    setSelectedRowKeys([]);
    setValidationAttempted(false);
  };
  if (!dirty && latest !== workspace && latest.version >= workspace.version) resetWorkspace(latest);
  const validationErrors = validationAttempted
    ? validateDataScopeRules(rules, workspace.resources, workspace.rules)
    : [];
  const resourceOptions = useMemo(
    () =>
      Object.keys(workspace.resources).map((value) => ({
        value,
        label:
          workspace.resourceNames[value] +
          (workspace.inactiveResources.includes(value) ? '（未启用）' : ''),
      })),
    [workspace],
  );
  const mutation = useCommandMutation({
    mutationFn: (submitted: RoleDataScopeWorkspace) =>
      roleApi.assignDataScopes({
        roleId: submitted.roleId,
        expectedDefaultRole: submitted.defaultRole,
        version: submitted.version,
        defaultDataScope: submitted.defaultDataScope,
        rules: submitted.rules,
      }),
    successMessage: '数据范围分配成功',
    onSuccess: async (version, submitted) => {
      // 事务返回实际版本。即使随后断网，下一轮编辑也以已提交内容为基线。
      const queryKey = roleQueryKeys.dataScopeWorkspace(submitted.roleId);
      await queryClient.cancelQueries({ queryKey, exact: true });
      const saved = { ...submitted, version };
      queryClient.setQueryData(queryKey, saved);
      resetWorkspace(saved);
      // 角色资料刷新失败也不能提前解锁，范围回填会替换全部草稿。
      const results = await Promise.allSettled([
        queryClient.invalidateQueries(
          { queryKey: roleQueryKeys.detail(workspace.roleId), exact: true },
          { throwOnError: true },
        ),
        queryClient.invalidateQueries(
          { queryKey: ['authorization-query'] },
          { throwOnError: true },
        ),
        refresh().then((next) => {
          if (!next) throw new Error('数据范围刷新失败');
          if (next.version >= version) resetWorkspace(next);
        }),
      ]);
      const failure = results.find((result) => result.status === 'rejected');
      if (failure) throw failure.reason;
    },
  });
  const conflict = isAssignmentConflict(mutation.error);
  const [refreshing, setRefreshing] = useState(false);
  const disabled = Boolean(error) || loading || mutation.isPending || refreshing || conflict;
  const refreshDraft = () =>
    confirmRoleRefresh(confirmOperation, dirty, async () => {
      setRefreshing(true);
      try {
        const next = await refresh();
        if (!next) return;
        resetWorkspace(next);
        mutation.reset();
      } finally {
        setRefreshing(false);
      }
    });
  const updateRule = (localKey: string, patch: Partial<RoleDataScopeRule>) =>
    setDrafts((current) =>
      current.map((rule) => (rule.localKey === localKey ? { ...rule, ...patch } : rule)),
    );
  const confirmSave = () => {
    if (disabled || !dirty) return;
    setValidationAttempted(true);
    const errors = validateDataScopeRules(rules, workspace.resources, workspace.rules);
    if (errors.length) {
      feedback.warning(errors[0]!.message);
      // 等字段错误状态完成渲染后聚焦，沿用明细表的浮动错误文案。
      requestAnimationFrame(() =>
        tableRef.current
          ?.querySelector<HTMLInputElement>('.ant-form-item-has-error input')
          ?.focus(),
      );
      return;
    }
    void confirmOperation({
      type: 'warning',
      title: '确认分配数据范围',
      description: `将修改角色“${workspace.roleNumber} — ${workspace.roleName}”的数据访问范围。${workspace.defaultRole ? '这是全局默认角色，所有有效任职的普通用户都会继承此范围。' : '此变更影响该角色用户可访问的业务数据。'}是否保存？`,
      confirmText: '保存',
      cancelText: '取消',
      onConfirm: () =>
        submitRoleAssignment(() =>
          mutation.mutateAsync({ ...workspace, defaultDataScope: defaultScope, rules }),
        ),
    });
  };
  const fieldError = (index: number, field: DataScopeRuleError['field']) => {
    const message = validationErrors.find(
      (entry) => entry.index === index && entry.field === field,
    )?.message;
    return { validateStatus: message ? ('error' as const) : undefined, help: message };
  };
  const columns: ColumnsType<DataScopeRuleDraft> = [
    {
      title: <RequiredDetailColumnTitle>资源名称</RequiredDetailColumnTitle>,
      width: 220,
      render: (_value, rule, index) =>
        isRetiredRule(rule, workspace.resources) ? (
          (workspace.resourceNames[rule.resourceType] ?? '未登记') + '（已停用）'
        ) : (
          <Form.Item {...fieldError(index, 'resourceType')}>
            <Select
              aria-label={`第${index + 1}行资源`}
              variant="borderless"
              disabled={disabled}
              value={rule.resourceType}
              showSearch={{ optionFilterProp: ['label', 'value'] }}
              options={resourceOptions}
              popupMatchSelectWidth={400}
              optionRender={({ data }) =>
                data.label === data.value ? data.label : data.label + ' · ' + data.value
              }
              onChange={(resourceType) =>
                updateRule(rule.localKey, { resourceType, action: undefined })
              }
            />
          </Form.Item>
        ),
    },
    {
      title: '资源编码',
      dataIndex: 'resourceType',
      width: 230,
      ellipsis: true,
    },
    {
      title: '操作',
      width: 205,
      render: (_value, rule, index) =>
        isRetiredRule(rule, workspace.resources) ? (
          rule.action ? (
            dataScopeActionLabel(rule.action)
          ) : (
            '资源默认'
          )
        ) : (
          <Form.Item {...fieldError(index, 'action')}>
            <Select
              aria-label={`第${index + 1}行操作`}
              variant="borderless"
              disabled={disabled}
              allowClear
              placeholder="资源默认（覆盖角色默认）"
              value={rule.action}
              options={(workspace.resources[rule.resourceType] ?? []).map((value) => ({
                value,
                label: dataScopeActionLabel(value),
              }))}
              onChange={(action) => updateRule(rule.localKey, { action })}
            />
          </Form.Item>
        ),
    },
    {
      title: <RequiredDetailColumnTitle>数据范围</RequiredDetailColumnTitle>,
      width: 170,
      render: (_value, rule, index) => (
        <Form.Item>
          <Select
            aria-label={`第${index + 1}行数据范围`}
            variant="borderless"
            disabled={disabled || isRetiredRule(rule, workspace.resources)}
            value={rule.scopeType}
            options={scopeOptions}
            onChange={(scopeType) => updateRule(rule.localKey, { scopeType })}
          />
        </Form.Item>
      ),
    },
    {
      title: '指定组织',
      render: (_value, rule, index) =>
        rule.scopeType === 'CUSTOM_ORGS' ? (
          <Form.Item {...fieldError(index, 'orgIds')}>
            <RefSelector<DataScopeOrgRecord>
              selectorKey={[
                'role-data-scope-organizations',
                workspace.roleId,
                rule.localKey,
                organizations,
              ]}
              mode="multiple"
              modalTitle="选择数据范围组织"
              placeholder="请选择组织"
              disabled={disabled || isRetiredRule(rule, workspace.resources)}
              value={resolveDataScopeOrganizations(rule.orgIds, organizations)}
              onChange={(selected) =>
                updateRule(rule.localKey, {
                  orgIds: (Array.isArray(selected) ? selected : []).map(
                    (organization) => organization.id,
                  ),
                })
              }
              fetchFn={async (params) => queryOrgOptions(organizations, params)}
              fieldNames={{ key: 'id', label: 'name' }}
              displayRender={(organization) => organization.namePath}
              columns={[
                { title: '编码', dataIndex: 'number', width: 160 },
                { title: '名称', dataIndex: 'name', width: 180 },
                { title: '长名称', dataIndex: 'namePath' },
              ]}
            />
          </Form.Item>
        ) : null,
    },
  ];
  return (
    <AssignmentPage
      access={assignmentAccess}
      loading={loading}
      saving={mutation.isPending}
      error={error}
      showHeaderContext={false}
      dirty={dirty}
      saveDisabled={disabled || !dirty}
      closeGuard={{ appNumber, tabKey }}
      onRetry={onRetry}
      onSave={confirmSave}
      onExit={() => useWorkbenchStore.getState().removeContentTab(appNumber, tabKey)}
    >
      <Form layout="vertical" className="sm-edit-form">
        <EditSectionCollapse
          defaultActiveKeys={['basic', 'rules']}
          items={[
            {
              key: 'basic',
              label: '基本信息',
              extra: (
                <EditSectionActionButton
                  disabled={Boolean(error) || loading || refreshing || mutation.isPending}
                  onClick={refreshDraft}
                >
                  刷新核对
                </EditSectionActionButton>
              ),
              notice:
                conflict ||
                (dirty &&
                  (workspace.version !== latest.version ||
                    workspace.defaultRole !== latest.defaultRole))
                  ? {
                      key: 'role-changed',
                      type: 'warning',
                      title: '角色已发生变化，未保存的修改已保留。请刷新核对后重新分配。',
                    }
                  : workspace.defaultRole
                    ? {
                        key: 'default-role',
                        type: 'warning',
                        title: '全局默认角色，数据范围由所有有效任职的普通用户继承。',
                      }
                    : undefined,
              children: (
                <FormFieldGrid>
                  <FormFieldCell>
                    <Form.Item className="sm-edit-field-content" label="角色编码">
                      <Input variant="underlined" value={workspace.roleNumber} readOnly />
                    </Form.Item>
                  </FormFieldCell>
                  <FormFieldCell>
                    <Form.Item className="sm-edit-field-content" label="角色名称">
                      <Input variant="underlined" value={workspace.roleName} readOnly />
                    </Form.Item>
                  </FormFieldCell>
                  <FormFieldCell>
                    <Form.Item className="sm-edit-field-content" label="默认数据范围">
                      <Select
                        aria-label="默认数据范围"
                        variant="underlined"
                        value={defaultScope}
                        options={scopeOptions.filter((option) => option.value !== 'CUSTOM_ORGS')}
                        onChange={setDefaultScope}
                        disabled={disabled}
                      />
                    </Form.Item>
                  </FormFieldCell>
                </FormFieldGrid>
              ),
            },
            {
              key: 'rules',
              label: '资源例外配置',
              extra: (
                <div className="sm-data-scope-actions">
                  <EditSectionActionButton
                    disabled={disabled || resourceOptions.length === 0}
                    onClick={() =>
                      setDrafts((current) => [
                        ...current,
                        createDataScopeRuleDraft({
                          resourceType: resourceOptions[0]!.value,
                          scopeType: 'ORG',
                          orgIds: [],
                        }),
                      ])
                    }
                  >
                    新增
                  </EditSectionActionButton>
                  <EditSectionActionButton
                    danger
                    disabled={disabled || selectedRowKeys.length === 0}
                    onClick={() => {
                      setDrafts((current) =>
                        current.filter((rule) => !selectedRowKeys.includes(rule.localKey)),
                      );
                      setSelectedRowKeys([]);
                    }}
                  >
                    删除
                  </EditSectionActionButton>
                </div>
              ),
              children: (
                <div ref={tableRef}>
                  <EditableDetailTable
                    editable={!disabled}
                    columns={columns}
                    dataSource={drafts}
                    rowKey="localKey"
                    selectedRowKeys={selectedRowKeys}
                    onSelectedRowKeysChange={setSelectedRowKeys}
                  />
                </div>
              ),
            },
          ]}
        />
      </Form>
    </AssignmentPage>
  );
};

const RoleDataScopeAssignmentPage = (props: PageComponentProps) => {
  const workspaceQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: roleQueryKeys.dataScopeWorkspace(props.billId),
    queryFn: () => roleApi.dataScopeWorkspace(props.billId!),
    enabled: Boolean(props.billId),
  });
  const orgQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: orgQueryKeys.options(),
    queryFn: orgApi.options,
  });
  const loading = workspaceQuery.isLoading || orgQuery.isLoading;
  const error = getBlockingQueryError(workspaceQuery) ?? getBlockingQueryError(orgQuery);
  const onRetry = () =>
    void Promise.all([workspaceQuery.isEnabled && workspaceQuery.refetch(), orgQuery.refetch()]);
  if (workspaceQuery.data && orgQuery.data) {
    return (
      <DataScopeEditor
        key={workspaceQuery.data.roleId}
        {...props}
        workspace={workspaceQuery.data}
        organizations={orgQuery.data}
        refresh={async () => {
          const result = await workspaceQuery.refetch();
          return result.isSuccess ? result.data : undefined;
        }}
        loading={loading}
        error={error}
        onRetry={onRetry}
      />
    );
  }
  return (
    <AssignmentPage
      access={assignmentAccess}
      loading={loading}
      saving={false}
      error={error}
      showHeaderContext={false}
      saveDisabled
      onRetry={onRetry}
      onSave={() => {}}
      onExit={() => useWorkbenchStore.getState().removeContentTab(props.appNumber, props.tabKey)}
    >
      {null}
    </AssignmentPage>
  );
};
export default RoleDataScopeAssignmentPage;
