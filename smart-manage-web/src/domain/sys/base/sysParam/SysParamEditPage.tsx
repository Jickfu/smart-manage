import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useEditSavePostCommit } from '@/domain/common/page/edit/useEditSavePostCommit';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import EditPage from '@/domain/common/page/edit/EditPage';
import { editFormSection } from '@/domain/common/page/edit/editPageSection';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import { RestoreDefault } from './RestoreDefault';
import { integerFields } from './integerFields';
import { useParameterDirectory, useParameterFeatureRefSelector } from './parameterDirectory';
import { useAvailableOrgRefSelector } from '@/domain/sys/base/org/refSelector/useAvailableOrgRefSelector';
import { orgApi } from '@/domain/sys/base/org/api';
import { orgQueryKeys } from '@/domain/sys/base/org/queryKeys';
import { sysParamApi } from './api';
import { sysParamAccess } from './permissions';
import { sysParamQueryKeys } from './queryKeys';

const SysParamEditPage = (props: PageComponentProps) => {
  const { appNumber, tabKey, operationType, billId } = props;
  const access = usePermissionAccess(sysParamAccess.prefix);
  const canView = access.can(sysParamAccess.permissions.detail);
  const canSave = access.can(sysParamAccess.permissions.save);
  const { isAddNew, afterSave, exit, savedWithoutDetail } = useEditSavePostCommit(
    props,
    sysParamQueryKeys.all,
    canView,
  );
  const administrator = useUserStore(selectIsAdministrator);
  const [restoreRevision, setRestoreRevision] = useState(0);
  const detailQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: sysParamQueryKeys.detail(billId),
    queryFn: () => sysParamApi.detail(billId!),
    enabled: Boolean(billId && canView),
  });
  const snapshot = useEditSnapshot(detailQuery.data);
  const detail = canView ? snapshot.data : undefined;
  const isRegistrationPolicy =
    detail?.number === 'SELF_REGISTRATION_POLICY' && detail.isSystem === true;
  const editable =
    canSave &&
    (isAddNew || canView) &&
    operationType !== OperationType.VIEW &&
    (!isRegistrationPolicy || administrator);
  const directory = useParameterDirectory(editable && (!billId || detail?.isSystem === false));
  const featureRefSelector = useParameterFeatureRefSelector(directory.data);
  const integerRule = detail?.integerRule;
  const policy = isRegistrationPolicy
    ? (detail.value ?? '').match(/^ORGANIZATION:([0-9]+):(.+)$/s)
    : null;
  const registrationOrgId = policy?.[1];
  const registrationPosition = policy?.[2];
  const registrationOrgSelector = useAvailableOrgRefSelector('选择注册组织');
  const registrationOrgQuery = useQuery({
    queryKey: orgQueryKeys.detail(registrationOrgId ?? null),
    queryFn: () => orgApi.detail(registrationOrgId!),
    enabled: canView && administrator && Boolean(registrationOrgId),
    retry: false,
    meta: { errorPresentation: 'local-initial' },
  });
  const registrationOrganization = registrationOrgQuery.data;
  const registrationMode = registrationOrgId
    ? 'ORGANIZATION'
    : detail?.value === 'UNASSIGNED'
      ? 'UNASSIGNED'
      : 'DISABLED';
  const fields = useMemo<EditField[]>(
    () => [
      {
        label: '参数编码',
        dataIndex: 'number',
        type: 'text',
        disabled: detail?.isSystem,
        rules: [
          { required: true, whitespace: true, message: '参数编码不能为空' },
          { max: 100, message: '参数编码不能超过100个字符' },
        ],
      },
      {
        label: '参数名称',
        dataIndex: 'name',
        type: 'text',
        disabled: detail?.isSystem,
        rules: [
          { required: true, whitespace: true, message: '参数名称不能为空' },
          { max: 200, message: '参数名称不能超过200个字符' },
        ],
      },
      {
        label: '所属功能',
        dataIndex: 'feature',
        type: 'ref-selector',
        disabled: detail?.isSystem,
        placeholder: '留空表示全局参数',
        refSelector: featureRefSelector,
      },
      ...(isRegistrationPolicy
        ? ([
            {
              label: '注册策略',
              dataIndex: 'registrationMode',
              type: 'select',
              options: [
                { label: '关闭注册', value: 'DISABLED' },
                { label: '开放注册，不分配部门', value: 'UNASSIGNED' },
                { label: '开放注册，分配到指定组织', value: 'ORGANIZATION' },
              ],
              rules: [{ required: true, message: '请选择注册策略' }],
            },
            {
              label: '注册组织',
              dataIndex: 'registrationOrganization',
              type: 'ref-selector',
              refSelector: registrationOrgSelector,
              tooltip: '选择分配到指定组织时必填',
            },
            {
              label: '默认职位',
              dataIndex: 'registrationPosition',
              type: 'text',
              tooltip: '选择分配到指定组织时必填',
              rules: [{ max: 100, message: '职位不能超过100个字符' }],
            },
          ] satisfies EditField[])
        : integerRule
          ? integerFields(integerRule)
          : ([
              { label: '参数值', dataIndex: 'value', type: 'textarea', fullWidth: true },
            ] satisfies EditField[])),
      {
        label: '描述',
        dataIndex: 'description',
        type: 'textarea',
        rules: [{ max: 500, message: '描述不能超过500个字符' }],
        fullWidth: true,
        disabled: detail?.isSystem,
      },
    ],
    [
      detail?.isSystem,
      featureRefSelector,
      isRegistrationPolicy,
      registrationOrgSelector,
      integerRule,
    ],
  );
  const initialValues = useMemo(
    () =>
      detail
        ? {
            number: detail.number,
            name: detail.name,
            value: integerRule
              ? detail.value?.trim()
                ? Number(detail.value)
                : null
              : (detail.value ?? ''),
            registrationMode,
            registrationOrganization: registrationOrgId
              ? {
                  id: registrationOrgId,
                  name: registrationOrganization?.name ?? `组织 ID ${registrationOrgId}`,
                }
              : undefined,
            registrationPosition,
            description: detail.description ?? '',
            feature: detail.feature ?? null,
          }
        : {},
    [
      detail,
      integerRule,
      registrationMode,
      registrationOrgId,
      registrationOrganization,
      registrationPosition,
    ],
  );
  const saveMutation = useCommandMutation({
    mutationFn: async (values: Record<string, unknown>) => {
      const feature = values.feature as { id?: string } | null;
      let value = String(values.value ?? '');
      if (isRegistrationPolicy) {
        value = String(values.registrationMode);
        if (value === 'ORGANIZATION') {
          const organization = values.registrationOrganization as { id?: string } | undefined;
          const position = String(values.registrationPosition ?? '').trim();
          if (!organization?.id || !position) throw new Error('请选择注册组织并填写默认职位');
          value = `ORGANIZATION:${organization.id}:${position}`;
        }
      }
      const savedId = await sysParamApi.save({
        id: billId,
        version: detail?.version,
        number: String(values.number).trim(),
        name: String(values.name).trim(),
        value,
        description: String(values.description ?? ''),
        featureId: feature?.id,
      });
      return savedId;
    },
    onSuccess: (savedId) => afterSave(savedId),
  });
  if (savedWithoutDetail) return null;
  const denied = !access.loading && !(isAddNew ? canSave : canView);
  const accessError = access.error ?? (denied ? new Error('没有访问此系统参数的权限') : null);
  return (
    <EditPage
      snapshot={snapshot}
      access={sysParamAccess}
      title="系统参数"
      editable={editable}
      dirtyRevision={restoreRevision}
      sections={[
        {
          ...editFormSection('basic', '基本信息', fields),
          extra: (fieldsEditable) =>
            fieldsEditable && (integerRule || isRegistrationPolicy) ? (
              <RestoreDefault
                rule={integerRule}
                onRestore={() => setRestoreRevision((revision) => revision + 1)}
              />
            ) : null,
        },
      ]}
      initialValues={initialValues}
      operationType={editable ? (operationType ?? OperationType.EDIT) : OperationType.VIEW}
      closeGuard={{ appNumber, tabKey }}
      loading={
        access.loading || isInitialQueryPending(detailQuery, registrationOrgQuery, directory)
      }
      error={
        accessError ??
        getBlockingQueryError(detailQuery) ??
        (directory.isEnabled ? getBlockingQueryError(directory) : null)
      }
      onRetry={() => {
        if (accessError) return void access.refetch();
        if (detailQuery.isEnabled) void detailQuery.refetch();
        if (directory.isEnabled) void directory.refetch();
      }}
      onSave={async (values) => {
        await saveMutation.mutateAsync(values);
      }}
      saving={saveMutation.isPending}
      onExit={exit}
    />
  );
};

export default SysParamEditPage;
