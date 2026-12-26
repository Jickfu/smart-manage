import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { ApiError } from '@/api/ApiError';
import { useMemo, useRef, useState } from 'react';
import type { Key } from 'react';
import type { ColumnsType } from 'antd/es/table';
import { Typography } from 'antd';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import EditPage from '@/domain/common/page/edit/EditPage';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { EditFormFields } from '@/domain/common/page/edit/EditFormFields';
import { EditableDetailTable } from '@/domain/common/component/EditableDetailTable';
import RefSelector from '@/domain/common/component/RefSelector';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useEditSavePostCommit } from '@/domain/common/page/edit/useEditSavePostCommit';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { EditSectionActionButton } from '@/domain/common/page/edit/EditSectionActionButton';
import { useUserRefSelector } from '@/domain/sys/base/user/refSelector/useUserRefSelector';
import { useOrgRefSelector } from '@/domain/sys/base/org/refSelector/useOrgRefSelector';
import { openApiPlatformApi } from './api';
import { openApiApplicationAccess } from './permissions';
import { openApiQueryKeys } from './queryKeys';
import { buildCatalogTree, catalogFilterFromTreeKey } from './catalogHierarchy';
import OpenApiCredentialSection from './OpenApiCredentialSection';
import type { OpenApiCredentialSectionRef } from './OpenApiCredentialSection';
import type {
  OpenApiApplicationForm,
  OpenApiCredential,
  OpenApiRelease,
  ReferenceRecord,
} from './types';
import './OpenApiPage.css';

type CatalogRecord = Pick<OpenApiRelease, 'operationKey' | 'apiNumber' | 'name'> &
  Record<string, unknown>;

/** 授权来自应用详情，目录只补充展示信息，按服务端每页上限读取。 */
async function loadGrantCatalog() {
  const releases: OpenApiRelease[] = [];
  const pageSize = 100;
  for (let pageNum = 1; ; pageNum += 1) {
    const page = await openApiPlatformApi.catalogList({ pageNum, pageSize });
    releases.push(...page.records);
    if (page.records.length === 0 || pageNum * pageSize >= page.total) return releases;
  }
}

const OpenApiApplicationEditPage = (props: PageComponentProps) => {
  const { appNumber, tabKey, billId, operationType } = props;
  const queryClient = useQueryClient();
  const feedback = useOperationFeedback();
  const {
    isAddNew: isAdd,
    afterSave,
    exit,
  } = useEditSavePostCommit(props, openApiQueryKeys.applicationRecords());
  const userRefSelector = useUserRefSelector({ title: '选择代理用户' });
  const orgRefSelector = useOrgRefSelector();
  const { can } = usePermissionAccess(openApiApplicationAccess.prefix);
  const credentialRef = useRef<OpenApiCredentialSectionRef>(null);
  const [credentialSelection, setCredentialSelection] = useState<OpenApiCredential[]>([]);
  const grantVersion = useRef<number | undefined>(undefined);
  const [draftGrants, setDraftGrants] = useState<{ version?: number; records: CatalogRecord[] }>();
  const [selectedGrantKeys, setSelectedGrantKeys] = useState<Key[]>([]);
  const [grantRevision, setGrantRevision] = useState(0);
  const detailQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: openApiQueryKeys.applicationDetail(billId),
    queryFn: async () => {
      const application = await openApiPlatformApi.applicationDetail(billId!);
      // 授权整组替换，缺失列表不能与用户主动清空混为一谈。
      if (!Array.isArray(application.operationKeys)) {
        throw new ApiError({ source: 'PROTOCOL', message: '应用授权信息不完整' });
      }
      return application;
    },
    enabled: Boolean(billId),
  });
  const hierarchyQuery = useQuery({
    queryKey: openApiQueryKeys.catalogList({ hierarchy: true }),
    queryFn: openApiPlatformApi.catalogHierarchy,
  });
  const catalogQuery = useQuery({
    queryKey: openApiQueryKeys.catalogList({ grantOptions: true }),
    queryFn: loadGrantCatalog,
    enabled: Boolean(detailQuery.data?.operationKeys?.length),
  });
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

  const authorizedApis = useMemo<CatalogRecord[]>(() => {
    const catalog = new Map(catalogQuery.data?.map((release) => [release.operationKey, release]));
    const records =
      draftGrants && draftGrants.version === detail?.version
        ? draftGrants.records
        : (detail?.operationKeys ?? []).map((operationKey) => ({
            operationKey,
            apiNumber: operationKey,
            name: '暂无目录信息',
          }));
    return records.map((record) => {
      const release = catalog.get(record.operationKey);
      return release ? { ...release } : record;
    });
  }, [catalogQuery.data, detail, draftGrants]);

  const updateGrants = (records: CatalogRecord[]) => {
    snapshot.capture();
    setDraftGrants({ version: detail?.version, records });
    setSelectedGrantKeys([]);
    setGrantRevision((current) => current + 1);
  };

  const basicFields = useMemo<EditField[]>(
    () => [
      {
        label: '系统编码',
        dataIndex: 'number',
        type: 'text',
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
    [orgRefSelector, userRefSelector],
  );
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
        ? { ...detail, proxyUser: detail.proxyUser, proxyOrg: detail.proxyOrg }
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
        number: String(values.number).trim(),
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
      await queryClient.cancelQueries(candidates);
      // 已打开的 API 可能从别处下线，候选错误由试调页处理，不影响应用自身的保存反馈。
      await Promise.all([
        afterSave(savedId, isAdd ? '新增成功，可以继续创建访问凭据' : '保存成功'),
        queryClient.invalidateQueries(candidates),
      ]);
    },
  });
  const grantColumns: ColumnsType<CatalogRecord> = [
    { title: 'API 编码', dataIndex: 'apiNumber', width: 210 },
    { title: 'API 名称', dataIndex: 'name', width: 220 },
    { title: 'URL', dataIndex: 'path', width: 360 },
    { title: '功能', dataIndex: 'featureName', width: 140 },
    { title: '所属应用', dataIndex: 'applicationName' },
  ];
  const catalogTree = buildCatalogTree(hierarchyQuery.data ?? []);
  const grantSelector = (
    <RefSelector<CatalogRecord>
      value={authorizedApis}
      onOpen={() => {
        grantVersion.current = detail?.version;
      }}
      onConfirm={() => {
        // 弹框中的旧授权不能与刷新后的版本一起整组覆盖。
        if (grantVersion.current === detail?.version) return true;
        feedback.warning('应用已更新，请取消选择，重新核对最新授权后再添加');
        return false;
      }}
      onChange={(value) => {
        updateGrants((value ?? []) as CatalogRecord[]);
      }}
      mode="tree-table-multiple"
      selectorKey={['openapi', 'grant-selector']}
      modalTitle="增加 API 授权"
      fieldNames={{ key: 'operationKey', label: 'name' }}
      displayRender={(record) => `${record.apiNumber} ${record.name}`}
      treeData={catalogTree as unknown as Record<string, unknown>[]}
      defaultTreeKey={catalogTree[0]?.key}
      treeFieldNames={{ key: 'key', title: 'title', children: 'children' }}
      fetchFn={async ({ pageNum, pageSize, keyword, parentId }) => {
        const result = await openApiPlatformApi.catalogList({
          pageNum,
          pageSize,
          keyword,
          ...catalogFilterFromTreeKey(parentId),
        });
        return { records: result.records.map((release) => ({ ...release })), total: result.total };
      }}
      columns={[
        { title: 'API 编码', dataIndex: 'apiNumber', width: 200 },
        { title: 'API 名称', dataIndex: 'name', width: 200 },
        { title: 'URL', dataIndex: 'path', width: 340 },
        { title: '功能', dataIndex: 'featureName', width: 130 },
        { title: '所属应用', dataIndex: 'applicationName' },
      ]}
      trigger={<EditSectionActionButton>增加</EditSectionActionButton>}
    />
  );

  return (
    <EditPage
      snapshot={snapshot}
      access={openApiApplicationAccess}
      title="第三方应用"
      sections={[
        {
          key: 'basic',
          label: '基本信息',
          content: (editable) => <EditFormFields fields={basicFields} editable={editable} />,
        },
        {
          key: 'access-policy',
          label: '访问策略',
          content: (editable) => <EditFormFields fields={policyFields} editable={editable} />,
        },
        {
          key: 'credentials',
          label: '访问凭据',
          content: (editable) => (
            <OpenApiCredentialSection
              ref={credentialRef}
              // 凭据独立保存和刷新，不属于应用资料与 API 授权草稿。
              application={detailQuery.data}
              editable={
                Boolean(detailQuery.data) &&
                editable &&
                can(openApiApplicationAccess.permissions.credential)
              }
              selectedKeys={validSelection.map((row) => row.id)}
              onSelectionChange={(keys) => {
                setCredentialSelection(credentials.filter((row) => keys.includes(row.id)));
              }}
            />
          ),
          extra: (editable) =>
            isAdd ? (
              <Typography.Text type="secondary">保存后再创建访问凭据</Typography.Text>
            ) : detailQuery.data &&
              editable &&
              can(openApiApplicationAccess.permissions.credential) ? (
              <>
                <EditSectionActionButton onClick={() => credentialRef.current?.create()}>
                  创建凭据
                </EditSectionActionButton>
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
            <EditableDetailTable<CatalogRecord>
              editable={editable && can(openApiApplicationAccess.permissions.grant)}
              rowKey="operationKey"
              columns={grantColumns}
              dataSource={authorizedApis}
              selectedRowKeys={selectedGrantKeys}
              onSelectedRowKeysChange={setSelectedGrantKeys}
            />
          ),
          extra: (editable) =>
            editable && can(openApiApplicationAccess.permissions.grant) ? (
              <>
                {grantSelector}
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
      error={getBlockingQueryError(detailQuery) as Error | null}
      onRetry={() => detailQuery.refetch()}
      onSave={
        can(openApiApplicationAccess.permissions.save) &&
        can(openApiApplicationAccess.permissions.grant)
          ? async (values) => save.mutateAsync(values).then(() => undefined)
          : undefined
      }
      saving={save.isPending}
      dirtyRevision={grantRevision}
      onExit={exit}
    />
  );
};

export default OpenApiApplicationEditPage;
