import { lazy, Suspense, useEffect, useMemo, useRef } from 'react';
import { Alert, ConfigProvider, Form, Select, Spin } from 'antd';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { createAccessDeniedError } from '@/domain/common/page/access/access';
import EditPage from '@/domain/common/page/edit/EditPage';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import { editFormSection } from '@/domain/common/page/edit/editPageSection';
import { useEditSnapshot, type EditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import { useEditSavePostCommit } from '@/domain/common/page/edit/useEditSavePostCommit';
import { defineRefSelector } from '@/domain/common/page/edit/defineRefSelector';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { OperationType, type PageComponentProps } from '@/domain/common/page/types';
import { useAvailableOrgRefSelector } from '@/domain/sys/base/org/refSelector/useAvailableOrgRefSelector';
import { businessCatalog } from '../design/businessCatalog';
import { designApi } from '../design/api';
import { designKeys } from '../design/queryKeys';
import {
  availableDetails,
  availableFields,
  hasAutomation,
  parseCondition,
  parseModel,
} from '../design/model';
import { designAccess } from '../design/permissions';
import ConditionEditor from '../design/ConditionEditor';
import type { Business, Definition } from '../design/types';
import { managementKeys } from './queryKeys';
import { managementAccess } from './permissions';
import { managementApi } from './api';
import type { BindingDetail } from './types';
import '../design/flow.css';

const ReadOnlyFlow = lazy(() => import('../design/ReadOnlyFlow'));
function buildDefinitionSelector(businesses: Business[]) {
  const catalog = businessCatalog(businesses);
  return defineRefSelector<Definition>({
    selectorKey: ['workflow', 'definition', catalog.scopeKey],
    mode: 'tree-table',
    treeData: catalog.treeData,
    defaultTreeKey: 'all',
    modalTitle: '选择流程',
    // 设计列表的“全部”允许找回隐藏流程，方案新选时只能在可见业务中检索。
    fetchFn: ({ parentId, ...params }) =>
      designApi.listPage({
        ...params,
        businessTypes: catalog.businessTypes(parentId) ?? businesses.map((item) => item.key),
      }),
    displayRender: (record) => record.name,
    fieldNames: { key: 'id', label: 'name' },
    columns: [
      { title: '流程编码', dataIndex: 'code', width: 160 },
      { title: '流程名称', dataIndex: 'name' },
      {
        title: '业务单据',
        dataIndex: 'businessType',
        width: 155,
        render: (key) => businesses.find((item) => item.key === key)?.name ?? String(key),
      },
      {
        title: '最新发布版',
        dataIndex: 'publishedVersion',
        width: 120,
        render: (value) => (value ? 'V' + String(value) : '未发布'),
      },
    ],
  });
}

function ReleaseFields({
  editable,
  snapshot,
  businesses,
  binding,
  canReadVersions,
}: {
  editable: boolean;
  snapshot: EditSnapshot;
  businesses: Business[];
  binding?: BindingDetail;
  canReadVersions: boolean;
}) {
  const definition = Form.useWatch('definition') as BindingDetail['definition'] | null | undefined;
  const administrator = useUserStore(selectIsAdministrator);
  const releaseId = Form.useWatch('releaseId') as string | undefined;
  const releases = useQuery({
    queryKey: designKeys.versions(definition?.id ?? ''),
    queryFn: () => designApi.versions(definition!.id),
    enabled: !!definition?.id && canReadVersions,
    meta: { errorPresentation: 'local-initial' },
  });
  const error = releases.isEnabled ? getBlockingQueryError(releases) : null;
  const versions = releases.isEnabled && !error ? releases.data : undefined;
  const version = versions?.find((item) => item.id === releaseId);
  // 隐藏业务的字段仅供当前已绑定流程回显和维护，不带入新选的流程。
  const bound =
    binding?.definition.id === definition?.id ? (binding?.boundBusiness ?? undefined) : undefined;
  const business =
    businesses.find((item) => item.key === definition?.businessType) ??
    (bound?.key === definition?.businessType ? bound : undefined);
  return (
    <>
      <FormFieldGrid>
        {!canReadVersions ? (
          <FormFieldCell>
            <Form.Item className="sm-edit-field-content" label="发布版本">
              <span className="sm-edit-readonly">
                {binding?.publishedVersion ? 'V' + binding.publishedVersion : '—'}
              </span>
            </Form.Item>
          </FormFieldCell>
        ) : (
          <FormFieldCell>
            <Form.Item
              className="sm-edit-field-content"
              label="发布版本"
              name="releaseId"
              rules={[{ required: true, message: '请选择已发布的流程版本' }]}
            >
              <Select
                variant="underlined"
                placeholder="请选择发布版本"
                loading={releases.isLoading}
                disabled={!editable || !definition || !versions}
                labelRender={({ label }) => {
                  // Select 会缓存已选项的文字。权限被收回或版本不再可见后，不能继续显示旧名称。
                  if (error || (versions && !version)) return '版本不可用';
                  return version ? label : '加载中';
                }}
                options={versions?.map((item) => ({
                  label: 'V' + item.publishedVersion + ' · ' + item.name,
                  value: item.id,
                  disabled: !administrator && typeof item.automationAuthorized === 'boolean',
                }))}
              />
            </Form.Item>
          </FormFieldCell>
        )}
        <FormFieldCell>
          <Form.Item className="sm-edit-field-content" label="业务单据">
            <span className="sm-edit-readonly">
              {business?.name ?? definition?.businessType ?? '—'}
              {business?.directoryHidden && '（目录已隐藏）'}
            </span>
          </Form.Item>
        </FormFieldCell>
        <FormFieldCell fullWidth>
          <Form.Item className="sm-edit-field-content" label="启动条件" name="condition">
            <ConditionEditor
              snapshot={snapshot}
              fields={availableFields(business)}
              details={availableDetails(business)}
              disabled={!editable || !business}
            />
          </Form.Item>
        </FormFieldCell>
      </FormFieldGrid>
      {error && (
        <ConfigProvider componentDisabled={false}>
          <RequestErrorState error={error} onRetry={() => void releases.refetch()} />
        </ConfigProvider>
      )}
      {definition && versions?.length === 0 && (
        <Alert type="warning" title="该流程没有发布版本，请先在流程设计中发布" showIcon />
      )}
      {version && (
        <Suspense fallback={<Spin />}>
          <ReadOnlyFlow model={version.model} />
        </Suspense>
      )}
    </>
  );
}
export default function ManagementEditPage(props: PageComponentProps) {
  const feedback = useOperationFeedback();
  const controls = usePermissionAccess(managementAccess.prefix);
  const canOpen = controls.can(
    props.billId ? managementAccess.permissions.detail : managementAccess.permissions.save,
  );
  const design = usePermissionAccess(designAccess.prefix);
  const canReadVersions = design.can(designAccess.permissions.detail);
  const canChooseVersion = canReadVersions && design.can(designAccess.permissions.list);
  const currentOrg = useUserStore((state) => state.userInfo?.currentOrgId);
  const currentOrgName = useUserStore((state) => state.userInfo?.currentOrgName);
  const administrator = useUserStore(selectIsAdministrator);
  const org = useAvailableOrgRefSelector('选择适用组织');
  const queryClient = useQueryClient();
  const detail = useQuery({
    queryKey: managementKeys.detail(props.billId),
    queryFn: () => managementApi.detail(props.billId!),
    enabled: Boolean(props.billId) && canOpen,
    meta: { errorPresentation: 'local-initial' },
  });
  const snapshot = useEditSnapshot(detail.data);
  const item = snapshot.data;
  const previousDefinitionId = useRef(item?.definition.id);
  useEffect(() => {
    previousDefinitionId.current = item?.definition.id;
  }, [item]);
  const businesses = useQuery({
    queryKey: designKeys.businesses,
    queryFn: designApi.businesses,
    enabled: canOpen,
    meta: { errorPresentation: 'local-initial' },
  });
  const definitionSelector = useMemo(
    () => buildDefinitionSelector(businesses.data ?? []),
    [businesses.data],
  );
  const canView = controls.can(managementAccess.permissions.detail);
  const { afterSave, exit, savedWithoutDetail } = useEditSavePostCommit(
    props,
    managementKeys.all,
    canView,
  );
  const initialValues = useMemo(
    () => ({
      name: item?.name,
      definition: item?.definition ?? null,
      // 已有方案未指定组织即适用全部组织，只有新增时才默认当前组织。
      org: props.billId
        ? (item?.org ?? null)
        : currentOrg
          ? { id: currentOrg, name: currentOrgName ?? currentOrg }
          : null,
      priority: item?.priority ?? 100,
      includeChildren: item?.includeChildren ?? false,
      condition: item?.condition ? parseCondition(item.condition) : undefined,
      releaseId: item?.releaseId,
    }),
    [currentOrg, currentOrgName, item, props.billId],
  );
  const save = useCommandMutation({
    mutationFn: managementApi.save,
    onSuccess: async (saved) => {
      if (canView) queryClient.setQueryData(managementKeys.detail(saved.id), saved);
      await afterSave(saved.id);
    },
  });
  const error =
    controls.error ??
    design.error ??
    (!controls.loading && !canOpen ? createAccessDeniedError('无权打开流程方案') : null) ??
    getBlockingQueryError(detail) ??
    getBlockingQueryError(businesses);
  const enabled = Boolean(detail.data?.enabled);
  // 受限方案不能通过改选普通版本绕过维护限制，是否收回授权不改变管理员要求。
  const restricted = !administrator && typeof detail.data?.automationAuthorized === 'boolean';
  // 条件弹窗挂在页面正文之外，整页阻断时也要同步撤销编辑能力。
  const canEdit =
    !error &&
    !enabled &&
    !restricted &&
    canChooseVersion &&
    controls.can(managementAccess.permissions.save);
  if (savedWithoutDetail) return null;
  const readOnlyReason = restricted
    ? '含脚本、业务服务或变量消息模板的方案仅管理员可维护。'
    : '方案已启用，请先在流程管理列表停用后再编辑。';
  return (
    <EditPage
      title="流程方案"
      access={managementAccess}
      operationType={canEdit ? (props.operationType ?? OperationType.EDIT) : OperationType.VIEW}
      editable={canEdit}
      saveBlocked={!canEdit}
      snapshot={snapshot}
      initialValues={initialValues}
      closeGuard={props}
      notice={
        enabled || restricted
          ? { key: restricted ? 'restricted' : 'enabled', type: 'info', title: readOnlyReason }
          : undefined
      }
      loading={isInitialQueryPending(detail, businesses) || design.loading || controls.loading}
      saving={save.isPending}
      error={error}
      onRetry={() => {
        if (!canOpen || design.error) {
          if (!canOpen) void controls.refetch();
          if (design.error) void design.refetch();
        } else void Promise.all([detail.isEnabled && detail.refetch(), businesses.refetch()]);
      }}
      sections={[
        editFormSection('binding', '适用方案', [
          {
            dataIndex: 'name',
            label: '方案名称',
            type: 'text',
            rules: [
              { required: true, whitespace: true, message: '请填写方案名称' },
              { max: 120, message: '方案名称最多填写 120 个字符' },
            ],
          },
          {
            dataIndex: 'definition',
            label: '流程',
            type: 'ref-selector',
            refSelector: definitionSelector,
            rules: [{ required: true, message: '请选择流程' }],
          },
          {
            dataIndex: 'org',
            label: '适用组织',
            type: 'ref-selector',
            refSelector: org,
            disabled: !administrator,
            placeholder: administrator ? '留空适用全部组织' : '当前组织',
          },
          {
            dataIndex: 'includeChildren',
            label: '包含下级',
            type: 'switch',
            disabled: !administrator,
          },
          {
            dataIndex: 'priority',
            label: '优先级',
            type: 'number',
            precision: 0,
            rules: [
              { required: true, message: '请输入优先级' },
              {
                type: 'integer',
                min: -2147483648,
                max: 2147483647,
                message: '优先级须为 -2147483648 至 2147483647 之间的整数',
              },
            ],
            tooltip: '优先级最高的一套生效，最高优先级并列时阻止提交',
          },
        ]),
        {
          key: 'version',
          label: '发布版本与启动条件',
          content: (editable) => (
            <ReleaseFields
              editable={editable}
              snapshot={snapshot}
              businesses={businesses.data ?? []}
              binding={item}
              canReadVersions={canOpen && !error && canChooseVersion}
            />
          ),
        },
      ]}
      onValuesChange={(changes, _, form) => {
        if ('definition' in changes) {
          // 选择器重选同一流程也会返回新对象，只有流程 ID 变化才应清除依赖字段。
          const nextId = (changes.definition as BindingDetail['definition'] | null)?.id;
          if (nextId !== previousDefinitionId.current) {
            previousDefinitionId.current = nextId;
            form.setFieldsValue({ releaseId: undefined, condition: undefined });
          }
        }
        if ('org' in changes && !changes.org) form.setFieldValue('includeChildren', false);
      }}
      onSave={async (values) => {
        const definition = values.definition as BindingDetail['definition'];
        if (
          definition.id !== item?.definition.id &&
          !businesses.data?.some((entry) => entry.key === definition.businessType)
        ) {
          feedback.warning('所选流程的业务单据已不可用，请重新选择流程');
          return false;
        }
        // 查询被拒后缓存仍存在，不能以旧版详情作为保存依据。
        const query = queryClient.getQueryState<Definition[]>(designKeys.versions(definition.id));
        const release =
          query && !getBlockingQueryError(query)
            ? query.data?.find((entry) => entry.id === values.releaseId)
            : undefined;
        const model = release && parseModel(release.model);
        if (!canChooseVersion || !release || !model) {
          feedback.warning('请确认选中的发布版本可用');
          return false;
        }
        if (!administrator && hasAutomation(model)) {
          feedback.warning('含脚本、业务服务或变量消息模板的方案仅管理员可维护');
          return false;
        }
        const orgId = (values.org as BindingDetail['org'])?.id;
        if (!administrator && (!currentOrg || currentOrg !== orgId || values.includeChildren)) {
          feedback.warning('仅可维护当前组织的方案，不能包含下级');
          return false;
        }
        await save.mutateAsync({
          id: item?.id,
          version: item?.version,
          name: String(values.name).trim(),
          definitionId: definition.id,
          releaseId: release.id,
          priority: Number(values.priority),
          condition: values.condition ? JSON.stringify(values.condition) : '',
          orgId,
          includeChildren: Boolean(orgId && values.includeChildren),
        });
      }}
      onExit={exit}
    />
  );
}
