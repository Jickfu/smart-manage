// @vitest-environment jsdom
import { act, type ReactNode, useImperativeHandle } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { Form } from 'antd';
import { QueryClient, QueryClientProvider, QueryObserver } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import { openApiQueryKeys } from '../queryKeys';
import { componentRegistry } from '@/domain/common/registry/componentRegistry';
import { useWorkbenchStore } from '@/stores/workbench';
import { OperationType } from '@/domain/common/page/types';
import OpenApiApplicationEditPage from './OpenApiApplicationEditPage';
import { openApiPlatformApi } from '../api';
import { openApiApplicationAccess } from '../permissions';
import type { OpenApiApplication, OpenApiGrant } from '../types';

const mocks = vi.hoisted(() => ({
  feedback: { success: vi.fn(), warning: vi.fn(), fromError: vi.fn() },
  toggle: vi.fn(),
}));
vi.mock('../api', () => ({
  openApiPlatformApi: {
    applicationSave: vi.fn(),
    applicationDetail: vi.fn(),
    applicationCheck: vi.fn(),
    catalogList: vi.fn(),
    catalogHierarchy: vi.fn(),
  },
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => mocks.feedback,
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));
vi.mock('@/domain/sys/base/user/refSelector/useUserRefSelector', () => ({
  useUserRefSelector: () => ({ modalTitle: '选择代理用户' }),
}));
vi.mock('@/domain/sys/base/org/refSelector/useAvailableOrgRefSelector', () => ({
  useAvailableOrgRefSelector: () => ({ modalTitle: '选择固定组织' }),
}));
vi.mock('@/domain/common/component/AppModal', () => ({
  default: ({
    open,
    title,
    children,
    footer,
  }: {
    open: boolean;
    title: string;
    children: ReactNode;
    footer: ReactNode;
  }) =>
    open ? (
      <section aria-label={title}>
        {children}
        {footer}
      </section>
    ) : null,
}));
vi.mock('@/domain/common/component/RefSelector', () => ({
  default: ({
    modalTitle,
    onOpen,
    fetchFn,
    onConfirm,
    onChange,
    disabled,
    trigger,
  }: {
    modalTitle: string;
    onOpen?: () => void;
    fetchFn: (args: {
      pageNum: number;
      pageSize: number;
      keyword: string;
      parentId: string;
    }) => Promise<unknown>;
    onConfirm?: (records: OpenApiGrant[]) => boolean | void;
    onChange?: (value: Record<string, string> | OpenApiGrant[]) => void;
    disabled?: boolean;
    trigger?: ReactNode;
  }) =>
    trigger ? (
      <>
        <button type="button" onClick={onOpen}>
          打开授权
        </button>
        <button
          type="button"
          onClick={() =>
            void fetchFn({
              pageNum: 2,
              pageSize: 20,
              keyword: 'query',
              parentId: 'feature:sys/base/basic-data',
            })
          }
        >
          查询授权
        </button>
        <button
          type="button"
          onClick={() => {
            const records: OpenApiGrant[] = [
              { operationKey: 'prior', registrationStatus: 'MATCHED', status: 'OFFLINE' },
            ];
            if (onConfirm?.(records) !== false) onChange?.(records);
          }}
        >
          确认授权
        </button>
        <button
          type="button"
          onClick={() => {
            const records: OpenApiGrant[] = [
              { operationKey: 'invalid', registrationStatus: 'MISMATCH' },
            ];
            if (onConfirm?.(records) !== false) onChange?.(records);
          }}
        >
          选择失效接口
        </button>
      </>
    ) : (
      <button
        type="button"
        disabled={disabled}
        onClick={() =>
          onChange?.({
            id: modalTitle === '选择代理用户' ? 'proxy-user' : 'proxy-org',
            number: 'TEST',
            name: modalTitle,
          })
        }
      >
        {modalTitle}
      </button>
    ),
}));
vi.mock('@/domain/common/component/EditableDetailTable', () => ({
  EditableDetailTable: ({
    dataSource,
    columns,
    onSelectedRowKeysChange,
  }: {
    dataSource: OpenApiGrant[];
    columns: Array<{
      dataIndex: string;
      render?: (value: unknown, record: OpenApiGrant) => ReactNode;
    }>;
    onSelectedRowKeysChange: (keys: string[]) => void;
  }) => (
    <>
      <button
        type="button"
        onClick={() => onSelectedRowKeysChange(dataSource.map((item) => item.operationKey))}
      >
        {dataSource.map((item) => item.apiNumber ?? item.operationKey).join(',')}
      </button>
      {dataSource.map((item) => (
        <span key={item.operationKey}>
          {columns.find((column) => column.dataIndex === 'status')?.render?.(item.status, item)}
        </span>
      ))}
    </>
  ),
}));
vi.mock('./OpenApiCredentialSection', () => ({
  default: function CredentialSectionStub({
    application,
    onSelectionChange,
    ref,
  }: {
    application?: OpenApiApplication;
    onSelectionChange: (keys: string[]) => void;
    ref: React.Ref<{ toggleSelected: typeof mocks.toggle }>;
  }) {
    const form = Form.useFormInstance();
    useImperativeHandle(ref, () => ({ toggleSelected: mocks.toggle }));
    return (
      <div aria-label="访问凭据明细">
        <button type="button" onClick={() => form.setFieldValue('encryptionAlgorithm', 'NONE')}>
          暂改算法
        </button>
        <button
          type="button"
          onClick={() =>
            form.setFieldValue('encryptionAlgorithm', application?.encryptionAlgorithm)
          }
        >
          恢复算法
        </button>
        {application?.credentials?.map((credential) => (
          <button
            key={credential.id}
            type="button"
            onClick={() => onSelectionChange([credential.id])}
          >
            {credential.name}
          </button>
        ))}
      </div>
    );
  },
}));

const componentKey = 'sys/openapi/application/edit';
const savedApplication: OpenApiApplication = {
  id: 'saved-application',
  number: 'PARTNER',
  name: '调用方系统',
  enabled: false,
  proxyUserId: 'proxy-user',
  proxyOrgId: 'proxy-org',
  proxyUser: { id: 'proxy-user', number: 'TEST', name: '选择代理用户' },
  proxyOrg: { id: 'proxy-org', number: 'TEST', name: '选择固定组织' },
  authenticationType: 'HMAC_SHA256',
  encryptionAlgorithm: 'AES_256_GCM',
  ipPolicyMode: 'DISABLED',
  version: 1,
  createTime: '2026-12-02 14:00:00',
  operationKeys: [],
  grants: [],
  credentials: [],
};
let root: Root;
let container: HTMLDivElement;
let queryClient: QueryClient;

function ActiveApplicationPage() {
  const workspace = useWorkbenchStore((state) => state.workspaces.openapi)!;
  const tab = workspace.contentTabs.find((item) => item.key === workspace.activeContentTabKey);
  if (!tab || tab.componentKey !== componentKey) return null;
  return (
    <OpenApiApplicationEditPage
      key={tab.key}
      appNumber="openapi"
      tabKey={tab.key}
      componentKey={componentKey}
      title="第三方应用"
      operationType={tab.operationType}
      billId={tab.billId}
      active
    />
  );
}

beforeEach(() => {
  vi.clearAllMocks();
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  vi.stubGlobal(
    'ResizeObserver',
    class {
      observe() {}
      unobserve() {}
      disconnect() {}
    },
  );
  vi.stubGlobal('matchMedia', () => ({
    matches: false,
    addListener: vi.fn(),
    removeListener: vi.fn(),
    addEventListener: vi.fn(),
    removeEventListener: vi.fn(),
  }));
  componentRegistry[componentKey] = {
    featureKey: 'sys/openapi/application',
    pageType: 'EDIT',
    title: '第三方应用',
    component: OpenApiApplicationEditPage,
  };
  useWorkbenchStore.setState({
    workspaces: {},
    beforeCloseCallbacks: {},
    failedCloseCallbacks: {},
  });
  const workbench = useWorkbenchStore.getState();
  workbench.initWorkspace('openapi', {
    id: 'openapi',
    domainNumber: 'sys',
    number: 'openapi',
    name: '开放平台',
    icon: '',
    iconColor: '',
    seq: 1,
    description: '',
  });
  workbench.openAddNewTab('openapi', componentKey);
  queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  queryClient.setQueryData(['current-user-permissions', openApiApplicationAccess.prefix], ['*']);
  vi.mocked(openApiPlatformApi.catalogList).mockResolvedValue({
    records: [],
    total: 0,
    pageNum: 1,
    pageSize: 20,
  });
  vi.mocked(openApiPlatformApi.catalogHierarchy).mockResolvedValue([]);
  vi.mocked(openApiPlatformApi.applicationSave).mockResolvedValue(savedApplication.id);
  vi.mocked(openApiPlatformApi.applicationDetail).mockResolvedValue(savedApplication);
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
});

afterEach(async () => {
  await act(async () => root.unmount());
  queryClient.clear();
  container.remove();
  useWorkbenchStore.setState({
    workspaces: {},
    beforeCloseCallbacks: {},
    failedCloseCallbacks: {},
  });
  delete componentRegistry[componentKey];
  vi.unstubAllGlobals();
});

async function click(label: string) {
  const button = [...container.querySelectorAll('button')].find(
    (item) => item.textContent?.replace(/\s+/g, '') === label,
  );
  expect(button).toBeTruthy();
  await act(async () => {
    button!.click();
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
}
async function input(label: string, value: string) {
  const formLabel = [...container.querySelectorAll('label')].find(
    (item) => item.textContent === label,
  )!;
  const field = document.getElementById(formLabel.htmlFor)!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(field, value);
    field.dispatchEvent(new Event('input', { bubbles: true }));
  });
}

async function renderExisting(readonly = false) {
  if (readonly)
    queryClient.setQueryData(
      ['current-user-permissions', openApiApplicationAccess.prefix],
      [openApiApplicationAccess.permissions.detail],
    );
  useWorkbenchStore
    .getState()
    .openBillTab('openapi', componentKey, savedApplication.id, OperationType.EDIT);
  await act(async () =>
    root.render(
      <QueryClientProvider client={queryClient}>
        <ActiveApplicationPage />
      </QueryClientProvider>,
    ),
  );
  await vi.waitFor(async () => {
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
    if (readonly) expect(container.textContent).toContain(savedApplication.name);
    else
      expect(container.querySelector<HTMLInputElement>('input[id$="_name"]')?.value).toBe(
        savedApplication.name,
      );
  });
}

it('凭据被其他人停用时，撤销旧选择，重新勾选后才可以启用', async () => {
  const credential = {
    id: 'cred',
    applicationId: savedApplication.id,
    keyId: 'key',
    name: '合作方',
    enabled: true,
    version: 1,
    createTime: savedApplication.createTime,
    encryptionAlgorithm: savedApplication.encryptionAlgorithm,
  };
  vi.mocked(openApiPlatformApi.applicationDetail).mockResolvedValue({
    ...savedApplication,
    credentials: [credential],
  });
  await renderExisting();
  await click('合作方');
  const toggle = () =>
    [...container.querySelectorAll('button')].find((button) =>
      /^(停用|启用)$/.test(button.textContent?.replace(/\s/g, '') ?? ''),
    )!;
  expect(toggle().textContent?.replace(/\s/g, '')).toBe('停用');
  const create = () =>
    [...container.querySelectorAll('button')].find((button) => button.textContent === '创建凭据')!;
  expect(create().disabled).toBe(false);
  await click('暂改算法');
  expect(container.textContent).toContain('请先保存报文加密方式');
  expect(create().disabled).toBe(true);
  expect(toggle().disabled).toBe(false);
  await click('恢复算法');
  expect(create().disabled).toBe(false);
  const changed = { ...credential, enabled: false, version: 2 };
  await act(async () => {
    queryClient.setQueryData(openApiQueryKeys.applicationDetail(savedApplication.id), {
      ...savedApplication,
      credentials: [changed],
    });
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(toggle().disabled).toBe(true);
  await click('启用');
  expect(mocks.toggle).not.toHaveBeenCalled();
  await click('合作方');
  await click('启用');
  expect(mocks.toggle).toHaveBeenCalledExactlyOnceWith(changed);
});

it('授权窗口打开后其他管理员撤销权限，旧选择不能写入新版本', async () => {
  vi.mocked(openApiPlatformApi.applicationDetail).mockResolvedValue({
    ...savedApplication,
    operationKeys: ['prior'],
    grants: [{ operationKey: 'prior', registrationStatus: 'MATCHED' }],
  });
  await renderExisting();
  await click('打开授权');
  await act(async () => {
    queryClient.setQueryData(openApiQueryKeys.applicationDetail(savedApplication.id), {
      ...savedApplication,
      version: 2,
    });
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  await click('确认授权');
  expect(mocks.feedback.warning).toHaveBeenCalledWith(expect.stringContaining('重新核对'));
  await input('系统名称', '修改名称');
  await click('保存');
  expect(openApiPlatformApi.applicationSave).toHaveBeenCalledWith(
    expect.objectContaining({ version: 2, operationKeys: [] }),
  );
});

it('详情展示授权摘要，系统编码只读，改名保留所有授权及缺失的目录记录', async () => {
  vi.mocked(openApiPlatformApi.applicationDetail).mockResolvedValue({
    ...savedApplication,
    operationKeys: ['first', 'last'],
    grants: [
      { operationKey: 'first', apiNumber: 'First', registrationStatus: 'MATCHED' },
      { operationKey: 'last', registrationStatus: 'MISSING' },
    ],
  });
  await renderExisting();
  expect(container.textContent).toContain('First,last');
  expect(container.textContent).toContain(savedApplication.number);
  expect(container.querySelector('input[id$="_number"]')).toBeNull();
  expect(openApiPlatformApi.catalogList).not.toHaveBeenCalled();
  expect(openApiPlatformApi.catalogHierarchy).not.toHaveBeenCalled();
  await input('系统名称', '新名称');
  await click('保存');
  expect(openApiPlatformApi.applicationSave).toHaveBeenCalledWith(
    expect.objectContaining({
      number: savedApplication.number,
      name: '新名称',
      operationKeys: ['first', 'last'],
    }),
  );
});

it('关闭正在检查的弹框后重新打开，不复用上次未返回的检查结果', async () => {
  const check = vi
    .mocked(openApiPlatformApi.applicationCheck)
    .mockImplementationOnce(() => new Promise(() => {}))
    .mockResolvedValueOnce([{ label: '访问凭据', passed: false, message: '无有效凭据' }]);
  await renderExisting(true);
  await click('接入检查');
  const previous = check.mock.calls[0]![1];
  await click('关闭');
  expect(previous.aborted).toBe(true);
  await click('接入检查');
  expect(check).toHaveBeenCalledTimes(2);
  await vi.waitFor(async () => {
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
    expect(container.textContent).toContain('无有效凭据');
  });
});

it('已打开的第三方应用失去详情权限时，即使仍有保存和授权权限也不继续编辑', async () => {
  await renderExisting();
  await act(async () => {
    queryClient.setQueryData(
      ['current-user-permissions', openApiApplicationAccess.prefix],
      [openApiApplicationAccess.permissions.save, openApiApplicationAccess.permissions.grant],
    );
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(container.querySelector('input[id$="_name"]')).toBeNull();
  expect(container.textContent).not.toContain('打开授权');
  expect(container.textContent).not.toContain('创建凭据');
  await act(async () => {
    await queryClient.invalidateQueries({ queryKey: openApiQueryKeys.applicationRecords() });
  });
  expect(openApiPlatformApi.applicationDetail).toHaveBeenCalledTimes(1);
});

it('只有应用详情权限时不加载授权或代理候选，可按需检查已保存配置', async () => {
  vi.mocked(openApiPlatformApi.applicationCheck)
    .mockResolvedValueOnce([
      { label: '代理用户', passed: true, message: '账号可用' },
      { label: '访问凭据', passed: true, warning: true, message: '有凭据即将到期' },
      { label: '授权', passed: false, message: '无可用 API' },
    ])
    .mockResolvedValueOnce([{ label: '授权', passed: true, message: '已授权 3 个 API' }]);
  await renderExisting(true);
  expect(container.textContent).not.toContain('打开授权');
  expect(container.textContent).not.toContain('创建凭据');
  expect(container.querySelector('input[id$="_name"]')).toBeNull();
  expect(openApiPlatformApi.applicationCheck).not.toHaveBeenCalled();
  expect(openApiPlatformApi.catalogList).not.toHaveBeenCalled();
  expect(openApiPlatformApi.catalogHierarchy).not.toHaveBeenCalled();
  await click('接入检查');
  expect(openApiPlatformApi.applicationCheck).toHaveBeenCalledExactlyOnceWith(
    savedApplication.id,
    expect.anything(),
  );
  await vi.waitFor(async () => {
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
    expect(container.textContent).toContain('账号可用');
  });
  expect(container.textContent).toContain('有凭据即将到期');
  expect(container.textContent).toContain('无可用 API');
  await click('关闭');
  await click('接入检查');
  await vi.waitFor(async () => {
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
    expect(container.textContent).toContain('已授权 3 个 API');
  });
  expect(container.textContent).not.toContain('无可用 API');
});

it('进入选择器才加载目录，分页搜索按功能过滤，允许预授权匹配但下线的接口', async () => {
  await renderExisting();
  expect(openApiPlatformApi.catalogHierarchy).not.toHaveBeenCalled();
  await click('打开授权');
  expect(openApiPlatformApi.catalogHierarchy).toHaveBeenCalledOnce();
  await click('查询授权');
  expect(openApiPlatformApi.catalogList).toHaveBeenCalledExactlyOnceWith({
    pageNum: 2,
    pageSize: 20,
    keyword: 'query',
    domainKey: 'sys',
    applicationKey: 'base',
    featureKey: 'basic-data',
  });
  await click('选择失效接口');
  expect(mocks.feedback.warning).toHaveBeenCalledWith(expect.stringContaining('无法新增授权'));
  await click('确认授权');
  expect(container.textContent).toContain('待保存');
  await click('保存');
  expect(openApiPlatformApi.applicationSave).toHaveBeenCalledWith(
    expect.objectContaining({ operationKeys: ['prior'] }),
  );
});

it('未改变选择直接确认不会锁定快照，编辑中刷新只同步原授权的发布状态', async () => {
  const granted: OpenApiApplication = {
    ...savedApplication,
    operationKeys: ['prior'],
    grants: [{ operationKey: 'prior', registrationStatus: 'MATCHED', status: 'PUBLISHED' }],
  };
  vi.mocked(openApiPlatformApi.applicationDetail).mockResolvedValue(granted);
  await renderExisting();
  await click('打开授权');
  await click('确认授权');
  const refresh = async (application: OpenApiApplication) =>
    act(async () => {
      queryClient.setQueryData(
        openApiQueryKeys.applicationDetail(savedApplication.id),
        application,
      );
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
  await refresh({ ...granted, version: 2, name: '外部改名' });
  expect(container.querySelector<HTMLInputElement>('input[id$="_name"]')?.value).toBe('外部改名');
  await input('系统名称', '我的草稿');
  await refresh({
    ...granted,
    version: 3,
    operationKeys: ['prior', 'extra'],
    grants: [
      { operationKey: 'prior', registrationStatus: 'MATCHED', status: 'OFFLINE' },
      { operationKey: 'extra', registrationStatus: 'MATCHED', status: 'PUBLISHED' },
    ],
  });
  expect(container.textContent).toContain('已下线');
  expect(container.textContent).not.toContain('extra');
  await click('保存');
  expect(openApiPlatformApi.applicationSave).toHaveBeenCalledWith(
    expect.objectContaining({ name: '我的草稿', version: 2, operationKeys: ['prior'] }),
  );
});

it('其他工作台下线 API 导致试调候选刷新失败，不误报应用保存刷新失败', async () => {
  const queryKey = openApiQueryKeys.testApplications('other-release', 1);
  const candidates = vi
    .fn()
    .mockRejectedValue(
      new ApiError({ source: 'API', apiCode: 100404, message: 'API 版本尚未发布' }),
    );
  queryClient.setQueryData(queryKey, []);
  const observer = new QueryObserver(queryClient, { queryKey, queryFn: candidates });
  const unsubscribe = observer.subscribe(() => {});
  try {
    await renderExisting();
    await input('系统名称', '新名称');
    await click('保存');
    await vi.waitFor(() => expect(mocks.feedback.success).toHaveBeenCalledWith('保存成功'));
    expect(candidates).toHaveBeenCalledOnce();
    expect(observer.getCurrentResult().isError).toBe(true);
    expect(mocks.feedback.warning).not.toHaveBeenCalled();
  } finally {
    unsubscribe();
  }
});

it('编辑应用期间凭据独立刷新，不覆盖应用草稿或版本', async () => {
  await renderExisting();
  await input('系统名称', '应用草稿');
  await act(async () => {
    queryClient.setQueryData(openApiQueryKeys.applicationDetail(savedApplication.id), {
      ...savedApplication,
      version: 2,
      credentials: [{ id: 'credential', name: '新增凭据' }],
    });
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(container.textContent).toContain('新增凭据');
  await click('保存');
  expect(openApiPlatformApi.applicationSave).toHaveBeenCalledWith(
    expect.objectContaining({ name: '应用草稿', version: 1 }),
  );
});

it('主动删除最后一项失效授权时可以保存空授权', async () => {
  vi.mocked(openApiPlatformApi.applicationDetail).mockResolvedValue({
    ...savedApplication,
    operationKeys: ['last'],
    grants: [{ operationKey: 'last', registrationStatus: 'MISSING' }],
  });
  await renderExisting();
  await click('last');
  await click('删除');
  await click('保存');
  expect(openApiPlatformApi.applicationSave).toHaveBeenCalledWith(
    expect.objectContaining({ operationKeys: [] }),
  );
});

it.each([false, true])(
  '新增用户没有凭据权限时普通提示成功，按详情权限 %s 决定是否晋升',
  async (detail) => {
    const permissions = openApiApplicationAccess.permissions;
    queryClient.setQueryData(
      ['current-user-permissions', openApiApplicationAccess.prefix],
      [permissions.save, permissions.grant, ...(detail ? [permissions.detail] : [])],
    );
    const listKey = openApiQueryKeys.applicationList({});
    queryClient.setQueryData(listKey, []);
    const homeKey = openApiQueryKeys.homeApplications();
    queryClient.setQueryData(homeKey, { enabled: 0 });
    await act(async () =>
      root.render(
        <QueryClientProvider client={queryClient}>
          <ActiveApplicationPage />
        </QueryClientProvider>,
      ),
    );
    const temporaryKey = useWorkbenchStore.getState().workspaces.openapi!.activeContentTabKey;
    expect(container.textContent).not.toContain('保存后再创建访问凭据');
    await input('系统编码', 'PARTNER');
    await input('系统名称', '调用方系统');
    await click('选择代理用户');
    await click('选择固定组织');
    await click('保存');
    await vi.waitFor(() => expect(mocks.feedback.success).toHaveBeenCalledWith('新增成功'));
    const tabs = useWorkbenchStore.getState().workspaces.openapi!.contentTabs;
    expect(tabs.some((item) => item.key === temporaryKey)).toBe(false);
    expect(tabs.some((item) => item.billId === savedApplication.id)).toBe(detail);
    expect(openApiPlatformApi.applicationDetail).toHaveBeenCalledTimes(detail ? 1 : 0);
    expect(queryClient.getQueryState(listKey)?.isInvalidated).toBe(true);
    expect(queryClient.getQueryState(homeKey)?.isInvalidated).toBe(true);
    expect(container.textContent).not.toContain('创建凭据');
  },
);

it('首次保存后将临时页签晋升为已有应用并显示访问凭据命令', async () => {
  await act(async () =>
    root.render(
      <QueryClientProvider client={queryClient}>
        <ActiveApplicationPage />
      </QueryClientProvider>,
    ),
  );
  const previousWorkspace = useWorkbenchStore.getState().workspaces.openapi!;
  const temporaryTabKey = previousWorkspace.activeContentTabKey;
  expect(container.textContent).toContain('保存后再创建访问凭据');
  expect(container.querySelector('[aria-label="访问凭据明细"]')).toBeTruthy();
  expect(container.textContent).not.toContain('创建凭据');
  await input('系统编码', 'PARTNER');
  await input('系统名称', '调用方系统');
  await click('选择代理用户');
  await click('选择固定组织');
  await click('保存');
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });

  expect(openApiPlatformApi.applicationSave).toHaveBeenCalledWith(
    expect.objectContaining({
      id: undefined,
      number: 'PARTNER',
      name: '调用方系统',
      proxyUserId: 'proxy-user',
      proxyOrgId: 'proxy-org',
    }),
  );
  const workspace = useWorkbenchStore.getState().workspaces.openapi!;
  const savedTab = workspace.contentTabs.find(
    (item) => item.key === workspace.activeContentTabKey,
  )!;
  expect(workspace.contentTabs.some((item) => item.key === temporaryTabKey)).toBe(false);
  expect(savedTab).toMatchObject({
    billId: savedApplication.id,
    operationType: OperationType.EDIT,
  });
  expect(openApiPlatformApi.applicationDetail).toHaveBeenCalledWith(savedApplication.id);
  expect(container.textContent).not.toContain('保存后再创建访问凭据');
  expect(
    [...container.querySelectorAll('button')].map((item) => item.textContent?.replace(/\s+/g, '')),
  ).toEqual(expect.arrayContaining(['创建凭据', '启用']));
});
