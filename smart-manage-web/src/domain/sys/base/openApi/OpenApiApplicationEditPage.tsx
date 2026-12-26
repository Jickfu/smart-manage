import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { ApiError } from '@/api/ApiError';
import { useEffect, useMemo, useRef, useState } from 'react';
import type { Key } from 'react';
import { Form, Typography } from 'antd';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import EditPage from '@/domain/common/page/edit/EditPage';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { EditFormFields } from '@/domain/common/page/edit/EditFormFields';
import { useEditSavePostCommit } from '@/domain/common/page/edit/useEditSavePostCommit';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { EditSectionActionButton } from '@/domain/common/page/edit/EditSectionActionButton';
import { useUserRefSelector } from '@/domain/sys/base/user/refSelector/useUserRefSelector';
import { useAvailableOrgRefSelector } from '@/domain/sys/base/org/refSelector/useAvailableOrgRefSelector';
import { openApiPlatformApi } from './api';
import { openApiApplicationAccess } from './permissions';
import { openApiQueryKeys } from './queryKeys';
import { OpenApiApplicationCheck } from './OpenApiApplicationCheck';
import {
  OpenApiApplicationGrantSelector,
  OpenApiApplicationGrantTable,
  type GrantRecord,
} from './OpenApiApplicationGrantSelector';
import OpenApiCredentialSection from './OpenApiCredentialSection';
import type { OpenApiCredentialSectionRef } from './OpenApiCredentialSection';
import type {
  EncryptionAlgorithm,
  OpenApiApplicationForm,
  OpenApiCredential,
  ReferenceRecord,
} from './types';
import './OpenApiPage.css';

function EditableBasicFields({ isAdd, editable }: { isAdd: boolean; editable: boolean }) {
  const userRefSelector = useUserRefSelector({ title: '选择代理用户' });
  const orgRefSelector = useAvailableOrgRefSelector('选择固定组织');
  const basicFields = useMemo<EditField[]>(
    () => [
      {
        label: '系统编码',
        dataIndex: 'number',
        type: isAdd ? 'text' : 'readonly',
        rules: [
          { required: true, message: '系统编码不能为空' },
          { pattern: /^[A-Za-z0-9._-]+$/, message: '仅允许字母、数字、点、下划线和横线' },
        ],
      },
      { label: '系统名称', dataIndex: 'name', type: 'text', rules: [{ required: true }] },
      {
        label: '代理用户',
        dataIndex: 'proxyUser',
        type: 'ref-selector',
        refSelector: userRefSelector,
        rules: [{ required: true, message: '请选择代理用户' }],
      },
      {
        label: '固定组织',
        dataIndex: 'proxyOrg',
        type: 'ref-selector',
        refSelector: orgRefSelector,
        rules: [{ required: true, message: '请选择固定组织' }],
      },
      { label: '描述', dataIndex: 'description', type: 'textarea', fullWidth: true },
    ],
    [isAdd, orgRefSelector, userRefSelector],
  );

  return <EditFormFields fields={basicFields} editable={editable} />;
}

const readonlyFields: EditField[] = [
  { label: '系统编码', dataIndex: 'number', type: 'readonly' },
  { label: '系统名称', dataIndex: 'name', type: 'readonly' },
  { label: '代理用户', dataIndex: 'proxyUserName', type: 'readonly' },
  { label: '固定组织', dataIndex: 'proxyOrgName', type: 'readonly' },
  { label: '描述', dataIndex: 'description', type: 'readonly', fullWidth: true },
];

function CreateCredentialAction({
  savedAlgorithm,
  onCreate,
}: {
  savedAlgorithm: EncryptionAlgorithm;
  onCreate: () => void;
}) {
  // 凭据命令立即生效，只有当前表单与后端已保存的算法一致时才能创建。
  const algorithm = Form.useWatch('encryptionAlgorithm', { preserve: true });
  const changed = algorithm !== savedAlgorithm;
  return (
    <>
      {changed && algorithm && (
        <Typography.Text type="warning">请先保存报文加密方式</Typography.Text>
      )}
      <EditSectionActionButton disabled={changed} onClick={onCreate}>
        创建凭据
      </EditSectionActionButton>
    </>
  );
}

const OpenApiApplicationEditPage = (props: PageComponentProps) => {
  const { appNumber, tabKey, billId, operationType } = props;
  const queryClient = useQueryClient();
  const feedback = useOperationFeedback();
  const [savedWithoutDetail, setSavedWithoutDetail] = useState(false);
  const [checkOpen, setCheckOpen] = useState(false);
  const {
    isAddNew: isAdd,
    afterSave,
    exit,
  } = useEditSavePostCommit(props, openApiQueryKeys.applicationRecords());
  const { can } = usePermissionAccess(openApiApplicationAccess.prefix);
  const canRead = can(openApiApplicationAccess.permissions.detail);
  const canCreateCredential = canRead && can(openApiApplicationAccess.permissions.credential);
  const credentialRef = useRef<OpenApiCredentialSectionRef>(null);
  const [credentialSelection, setCredentialSelection] = useState<OpenApiCredential[]>([]);
  const canEdit =
    operationType !== OperationType.VIEW &&
    can(openApiApplicationAccess.permissions.save) &&
    can(openApiApplicationAccess.permissions.grant);
  const [draftGrants, setDraftGrants] = useState<{ version?: number; records: GrantRecord[] }>();
  const [selectedGrantKeys, setSelectedGrantKeys] = useState<Key[]>([]);
  const [grantRevision, setGrantRevision] = useState(0);
  const detailQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: openApiQueryKeys.applicationDetail(billId),
    queryFn: async () => {
      const application = await openApiPlatformApi.applicationDetail(billId!);
      // 授权整组替换，缺失列表不能与用户主动清空混为一谈。
      const keys = new Set(application.grants?.map((grant) => grant.operationKey));
      if (
        !Array.isArray(application.operationKeys) ||
        !Array.isArray(application.grants) ||
        keys.size !== application.operationKeys.length ||
        application.operationKeys.some((operationKey) => !keys.has(operationKey))
      ) {
        throw new ApiError({ source: 'PROTOCOL', message: '应用授权信息不完整' });
      }
      return application;
    },
    enabled: Boolean(billId),
  });
  const detailError = getBlockingQueryError(detailQuery);
  const snapshot = useEditSnapshot(detailQuery.data);
  const detail = snapshot.data;
  // 刷新不能把旧选择自动解释为对新版凭据的反向操作。版本变化后须重新勾选。
  const credentials = detailQuery.data?.credentials ?? [];
  const validSelection = credentialSelection.every((selected) =>
    credentials.some(
      (row) =>
        row.id === selected.id &&
        row.version === selected.version &&
        row.enabled === selected.enabled,
    ),
  )
    ? credentialSelection
    : [];
  const selectedCredential = validSelection.length === 1 ? validSelection[0] : undefined;

  const authorizedApis = useMemo<GrantRecord[]>(() => {
    const chosen =
      draftGrants && draftGrants.version === detail?.version
        ? draftGrants.records
        : (detail?.grants ?? []);
    // 只同步授权行的展示字段。草稿中的授权集合和应用版本必须保留在同一快照。
    const latest = new Map(detailQuery.data?.grants?.map((grant) => [grant.operationKey, grant]));
    return chosen.map((grant) => ({ ...(latest.get(grant.operationKey) ?? grant) }));
  }, [detail, detailQuery.data, draftGrants]);

  const updateGrants = (records: GrantRecord[]) => {
    const selected = new Set(authorizedApis.map((record) => record.operationKey));
    if (selected.size === records.length && records.every((row) => selected.has(row.operationKey)))
      return;
    snapshot.capture();
    setDraftGrants({ version: detail?.version, records });
    setSelectedGrantKeys([]);
    setGrantRevision((current) => current + 1);
  };

  const policyFields = useMemo<EditField[]>(
    () => [
      {
        label: '认证方式',
        dataIndex: 'authenticationType',
        type: 'select',
        options: [{ label: 'HMAC-SHA256 签名认证', value: 'HMAC_SHA256' }],
        rules: [{ required: true }],
      },
      {
        label: '报文加密',
        dataIndex: 'encryptionAlgorithm',
        type: 'select',
        options: [
          { label: '无加密', value: 'NONE' },
          { label: 'AES-256-GCM', value: 'AES_256_GCM' },
          { label: 'SM4-GCM（国密）', value: 'SM4_GCM' },
        ],
        rules: [{ required: true }],
      },
      {
        label: 'IP 访问策略',
        dataIndex: 'ipPolicyMode',
        type: 'select',
        options: [
          { label: '不限制', value: 'DISABLED' },
          { label: '白名单', value: 'WHITELIST' },
          { label: '黑名单', value: 'BLACKLIST' },
        ],
        rules: [{ required: true }],
      },
      {
        label: 'IP 地址或 CIDR',
        dataIndex: 'ipRanges',
        type: 'textarea',
        fullWidth: true,
        placeholder: '每行一个地址或网段，例如 10.10.0.0/16',
      },
    ],
    [],
  );
  const initialValues = useMemo(
    () =>
      detail
        ? {
            ...detail,
            proxyUserName: detail.proxyUser?.name,
            proxyOrgName: detail.proxyOrg?.namePath ?? detail.proxyOrg?.name,
          }
        : {
            authenticationType: 'HMAC_SHA256',
            encryptionAlgorithm: 'AES_256_GCM',
            ipPolicyMode: 'DISABLED',
          },
    [detail],
  );
  const save = useCommandMutation({
    mutationFn: async (values: Record<string, unknown>) => {
      const proxyUser = values.proxyUser as ReferenceRecord;
      const proxyOrg = values.proxyOrg as ReferenceRecord;
      return openApiPlatformApi.applicationSave({
        ...(values as unknown as OpenApiApplicationForm),
        id: billId,
        version: detail?.version,
        number: detail?.number ?? String(values.number).trim(),
        name: String(values.name).trim(),
        proxyUserId: proxyUser.id,
        proxyOrgId: proxyOrg.id,
        ipRanges: String(values.ipRanges ?? '').trim() || undefined,
        description: String(values.description ?? '').trim() || undefined,
        operationKeys: authorizedApis.map((release) => release.operationKey),
      });
    },
    onSuccess: async (savedId) => {
      // 首次查询尚无缓存时，直接失效会复用写入前的旧请求。
      const candidates = { queryKey: openApiQueryKeys.testApplicationLists() };
      const granted = { queryKey: openApiQueryKeys.grantedApplicationLists() };
      await queryClient.cancelQueries({ queryKey: openApiQueryKeys.applications() });
      // 保存与查看分属不同权限。仅有新增权限时刷新列表并关闭临时页签，避免晋升后请求无权详情。
      const closeAfterSave = isAdd && !canRead;
      if (closeAfterSave) setSavedWithoutDetail(true);
      // 已打开的 API 可能从别处下线，候选错误由试调页处理，不影响应用自身的保存反馈。
      await Promise.all([
        closeAfterSave
          ? refreshEditQueries(queryClient, [openApiQueryKeys.applicationLists()])
          : afterSave(
              savedId,
              isAdd && canCreateCredential ? '新增成功，可以继续创建访问凭据' : undefined,
            ),
        queryClient.invalidateQueries(candidates),
        queryClient.invalidateQueries(granted),
      ]);
      if (closeAfterSave) feedback.success('新增成功');
    },
  });
  // 先卸载已保存的表单，释放其未保存校验，再通过工作台的正常退出流程关页。
  useEffect(() => {
    if (savedWithoutDetail) void exit();
  }, [exit, savedWithoutDetail]);
  if (savedWithoutDetail) return null;
  return (
    <>
      <EditPage
        snapshot={snapshot}
        access={openApiApplicationAccess}
        title="第三方应用"
        headerActions={[
          { builtin: 'save' },
          ...(!isAdd
            ? [
                {
                  key: 'check',
                  label: '接入检查',
                  permission: openApiApplicationAccess.permissions.detail,
                  disabled: !detailQuery.data || Boolean(detailError),
                  onClick: () => setCheckOpen(true),
                },
              ]
            : []),
          { builtin: 'exit' },
        ]}
        sections={[
          {
            key: 'basic',
            label: '基本信息',
            content: (editable) =>
              canEdit ? (
                <EditableBasicFields isAdd={isAdd} editable={editable} />
              ) : (
                <EditFormFields fields={readonlyFields} editable={false} />
              ),
          },
          {
            key: 'access-policy',
            label: '访问策略',
            content: (editable) => (
              <EditFormFields fields={policyFields} editable={editable && canEdit} />
            ),
          },
          {
            key: 'credentials',
            label: '访问凭据',
            content: (editable) => (
              <OpenApiCredentialSection
                ref={credentialRef}
                // 凭据独立保存和刷新，不属于应用资料与 API 授权草稿。
                application={detailQuery.data}
                editable={Boolean(detailQuery.data) && editable && canCreateCredential}
                selectedKeys={validSelection.map((row) => row.id)}
                onSelectionChange={(keys) => {
                  setCredentialSelection(credentials.filter((row) => keys.includes(row.id)));
                }}
              />
            ),
            extra: (editable) =>
              isAdd && canCreateCredential ? (
                <Typography.Text type="secondary">保存后再创建访问凭据</Typography.Text>
              ) : detailQuery.data && editable && canCreateCredential ? (
                <>
                  <CreateCredentialAction
                    savedAlgorithm={detailQuery.data.encryptionAlgorithm}
                    onCreate={() => credentialRef.current?.create()}
                  />
                  <EditSectionActionButton
                    disabled={!selectedCredential}
                    danger={selectedCredential?.enabled}
                    onClick={() => {
                      if (selectedCredential)
                        credentialRef.current?.toggleSelected(selectedCredential);
                    }}
                  >
                    {selectedCredential?.enabled ? '停用' : '启用'}
                  </EditSectionActionButton>
                </>
              ) : undefined,
          },
          {
            key: 'api-grants',
            label: 'API 授权',
            content: (editable) => (
              <OpenApiApplicationGrantTable
                editable={editable && canEdit}
                value={authorizedApis}
                persistedKeys={detailQuery.data?.operationKeys}
                selectedKeys={selectedGrantKeys}
                onSelectionChange={setSelectedGrantKeys}
              />
            ),
            extra: (editable) =>
              editable && canEdit ? (
                <>
                  <OpenApiApplicationGrantSelector
                    version={detail?.version}
                    persistedKeys={detail?.operationKeys}
                    value={authorizedApis}
                    onChange={updateGrants}
                  />
                  <EditSectionActionButton
                    danger
                    disabled={selectedGrantKeys.length === 0}
                    onClick={() => {
                      const removedKeys = new Set(selectedGrantKeys.map(String));
                      updateGrants(
                        authorizedApis.filter((release) => !removedKeys.has(release.operationKey)),
                      );
                    }}
                  >
                    删除
                  </EditSectionActionButton>
                </>
              ) : undefined,
          },
        ]}
        initialValues={initialValues}
        operationType={operationType ?? OperationType.EDIT}
        closeGuard={{ appNumber, tabKey }}
        loading={isInitialQueryPending(detailQuery)}
        saveBlocked={!isAdd && !detail}
        error={detailError}
        onRetry={() => detailQuery.refetch()}
        onSave={
          canEdit ? async (values) => save.mutateAsync(values).then(() => undefined) : undefined
        }
        saving={save.isPending}
        dirtyRevision={grantRevision}
        onExit={exit}
      />
      {checkOpen && detailQuery.data && !detailError && canRead && (
        <OpenApiApplicationCheck
          applicationId={detailQuery.data.id}
          onClose={() => setCheckOpen(false)}
        />
      )}
    </>
  );
};

export default OpenApiApplicationEditPage;
