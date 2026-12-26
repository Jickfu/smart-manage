// @vitest-environment jsdom
import { act, type ReactNode, useImperativeHandle } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider, QueryObserver } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import { openApiQueryKeys } from './queryKeys';
import { componentRegistry } from '@/domain/common/registry/componentRegistry';
import { useWorkbenchStore } from '@/stores/workbench';
import { OperationType } from '@/domain/common/page/types';
import OpenApiApplicationEditPage from './OpenApiApplicationEditPage';
import { openApiPlatformApi } from './api';
import { openApiApplicationAccess } from './permissions';
import type { OpenApiApplication, OpenApiRelease } from './types';

const mocks = vi.hoisted(() => ({
  feedback: { success: vi.fn(), warning: vi.fn(), fromError: vi.fn() },
  toggle: vi.fn(),
}));
vi.mock('./api', () => ({
  openApiPlatformApi: {
    applicationSave: vi.fn(),
    applicationDetail: vi.fn(),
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
vi.mock('@/domain/sys/base/org/refSelector/useOrgRefSelector', () => ({
  useOrgRefSelector: () => ({ modalTitle: '选择固定组织' }),
}));
vi.mock('@/domain/common/component/RefSelector', () => ({
  default: ({
    modalTitle,
    onOpen,
    onConfirm,
    onChange,
    disabled,
    trigger,
  }: {
    modalTitle: string;
    onOpen?: () => void;
    onConfirm?: () => boolean;
    onChange?: (value: Record<string, string> | Record<string, string>[]) => void;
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
          onClick={() => {
            if (onConfirm?.() !== false) onChange?.([{ operationKey: 'prior' }]);
          }}
        >
          确认授权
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
    onSelectedRowKeysChange,
  }: {
    dataSource: OpenApiRelease[];
    onSelectedRowKeysChange: (keys: string[]) => void;
  }) => (
    <button
      type="button"
      onClick={() => onSelectedRowKeysChange(dataSource.map((item) => item.operationKey))}
    >
      {dataSource.map((item) => item.apiNumber).join(',')}
    </button>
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
    useImperativeHandle(ref, () => ({ toggleSelected: mocks.toggle }));
    return (
      <div aria-label="访问凭据明细">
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

const componentKey = 'sys/base/openapi-application/edit';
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
  credentials: [],
};
let root: Root;
let container: HTMLDivElement;
let queryClient: QueryClient;

function ActiveApplicationPage() {
  const workspace = useWorkbenchStore((state) => state.workspaces.base)!;
  const tab = workspace.contentTabs.find((item) => item.key === workspace.activeContentTabKey)!;
  return (
    <OpenApiApplicationEditPage
      key={tab.key}
      appNumber="base"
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
    featureKey: 'sys/base/openapi-application',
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
  workbench.initWorkspace('base', {
    id: 'base',
    domainNumber: 'sys',
    number: 'base',
    name: '基础平台',
    icon: '',
    iconColor: '',
    seq: 1,
    description: '',
  });
  workbench.openAddNewTab('base', componentKey);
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

async function renderExisting() {
  useWorkbenchStore
    .getState()
    .openBillTab('base', componentKey, savedApplication.id, OperationType.EDIT);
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

it.each(['pending', 'failed'])('目录 %s 时改名仍保留详情中的所有授权', async (status) => {
  vi.mocked(openApiPlatformApi.applicationDetail).mockResolvedValue({
    ...savedApplication,
    operationKeys: ['first', 'last'],
  });
  if (status === 'pending')
    vi.mocked(openApiPlatformApi.catalogList).mockImplementation(() => new Promise(() => {}));
  else vi.mocked(openApiPlatformApi.catalogList).mockRejectedValue(new Error('unavailable'));
  await renderExisting();
  await input('系统名称', '新名称');
  await click('保存');
  expect(openApiPlatformApi.applicationSave).toHaveBeenCalledWith(
    expect.objectContaining({ name: '新名称', operationKeys: ['first', 'last'] }),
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

it('目录跨页补充显示，主动删除最后一项时可以保存空授权', async () => {
  vi.mocked(openApiPlatformApi.applicationDetail).mockResolvedValue({
    ...savedApplication,
    operationKeys: ['last'],
  });
  vi.mocked(openApiPlatformApi.catalogList).mockImplementation(async ({ pageNum }) => ({
    total: 101,
    pageNum: pageNum!,
    pageSize: 100,
    records: [
      (pageNum === 1
        ? { operationKey: 'first', apiNumber: 'First' }
        : { operationKey: 'last', apiNumber: 'Last' }) as OpenApiRelease,
    ],
  }));
  await renderExisting();
  await vi.waitFor(async () => {
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
    expect(container.textContent).toContain('Last');
  });
  expect(openApiPlatformApi.catalogList).toHaveBeenCalledWith({ pageNum: 2, pageSize: 100 });
  await click('Last');
  await click('删除');
  await click('保存');
  expect(openApiPlatformApi.applicationSave).toHaveBeenCalledWith(
    expect.objectContaining({ operationKeys: [] }),
  );
});

it('首次保存后将临时页签晋升为已有应用并显示访问凭据命令', async () => {
  await act(async () =>
    root.render(
      <QueryClientProvider client={queryClient}>
        <ActiveApplicationPage />
      </QueryClientProvider>,
    ),
  );
  const previousWorkspace = useWorkbenchStore.getState().workspaces.base!;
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
  const workspace = useWorkbenchStore.getState().workspaces.base!;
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
