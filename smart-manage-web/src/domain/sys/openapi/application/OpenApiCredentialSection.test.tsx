// @vitest-environment jsdom
import { act, createRef, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import dayjs from 'dayjs';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import OpenApiCredentialSection, {
  type OpenApiCredentialSectionRef,
} from './OpenApiCredentialSection';
import { openApiPlatformApi } from '../api';
import { openApiQueryKeys } from '../queryKeys';
import type { OneTimeCredential, OpenApiApplication } from '../types';

const mocks = vi.hoisted(() => ({
  feedback: { success: vi.fn(), warning: vi.fn(), fromError: vi.fn() },
}));

vi.mock('../api', () => ({
  openApiPlatformApi: { credentialCreate: vi.fn(), credentialEnable: vi.fn() },
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => mocks.feedback,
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
vi.mock('@/domain/common/component/EditableDetailTable', () => ({
  EditableDetailTable: () => <div aria-label="凭据列表" />,
}));
vi.mock('@/domain/common/component/BeijingDatePicker', () => ({
  BeijingDatePicker: ({ onChange }: { onChange: (value: ReturnType<typeof dayjs>) => void }) => (
    <button type="button" onClick={() => onChange(dayjs('2027-01-03 16:45:12'))}>
      设置过期时间
    </button>
  ),
}));

const application: OpenApiApplication = {
  id: 'application-id',
  number: 'CALLER',
  name: '调用方',
  enabled: false,
  proxyUserId: 'user-id',
  proxyOrgId: 'org-id',
  authenticationType: 'HMAC_SHA256',
  encryptionAlgorithm: 'NONE',
  ipPolicyMode: 'DISABLED',
  version: 1,
  createTime: '2026-12-02 12:00:00',
};
const credential: OneTimeCredential = {
  id: 'credential-id',
  applicationId: application.id,
  keyId: 'test-key-id',
  name: '测试凭据',
  enabled: true,
  encryptionAlgorithm: 'NONE',
  version: 1,
  createTime: application.createTime,
  signingSecret: 'synthetic-signing-secret',
  oneTimeVisible: true,
};

let root: Root;
let container: HTMLDivElement;
let queryClient: QueryClient;
const sectionRef = createRef<OpenApiCredentialSectionRef>();

beforeEach(() => {
  vi.clearAllMocks();
  vi.useFakeTimers();
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  vi.stubGlobal('matchMedia', () => ({
    matches: false,
    addListener: vi.fn(),
    removeListener: vi.fn(),
    addEventListener: vi.fn(),
    removeEventListener: vi.fn(),
  }));
  queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  vi.mocked(openApiPlatformApi.credentialCreate).mockResolvedValue(credential);
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
});

afterEach(async () => {
  await act(async () => root.unmount());
  queryClient.clear();
  // 表单延迟状态回调须在 jsdom 销毁前执行，避免跨测试环境访问 window。
  await act(async () => vi.runAllTimersAsync());
  expect(vi.getTimerCount()).toBe(0);
  vi.useRealTimers();
  container.remove();
  vi.unstubAllGlobals();
});

async function renderSection(saved = true) {
  await act(async () =>
    root.render(
      <QueryClientProvider client={queryClient}>
        <OpenApiCredentialSection
          ref={sectionRef}
          application={saved ? application : undefined}
          editable={saved}
          selectedKeys={[]}
          onSelectionChange={() => {}}
        />
      </QueryClientProvider>,
    ),
  );
}

async function click(label: string) {
  const button = [...container.querySelectorAll('button')].find(
    (item) => item.textContent?.replace(/\s+/g, '') === label,
  );
  expect(button).toBeTruthy();
  await act(async () => {
    button!.click();
    await vi.advanceTimersByTimeAsync(0);
  });
}

it('通过真实字段规范化提交过期时间，并在关闭一次性凭据后清除展示', async () => {
  const applicationList = openApiQueryKeys.applicationList({});
  queryClient.setQueryData(applicationList, [application]);
  await renderSection();
  await act(async () => sectionRef.current!.create());
  const nameInput = container.querySelector<HTMLInputElement>('input[id$="name"]')!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
      nameInput,
      '测试凭据',
    );
    nameInput.dispatchEvent(new Event('input', { bubbles: true }));
  });
  await click('设置过期时间');
  await click('创建');
  expect(openApiPlatformApi.credentialCreate).toHaveBeenCalledWith({
    applicationId: application.id,
    name: '测试凭据',
    expiresAt: '2027-01-03 16:45:12',
  });
  expect(container.textContent).toContain(credential.signingSecret);
  expect(container.textContent).toContain(credential.encryptionAlgorithm);
  expect(container.textContent).not.toContain('请求加密密钥');
  expect(queryClient.getQueryState(applicationList)?.isInvalidated).toBe(true);
  expect(
    queryClient
      .getMutationCache()
      .getAll()
      .map(({ state }) => state.data),
  ).toEqual(['NONE']);
  await click('我已安全保存');
  expect(container.textContent).not.toContain(credential.signingSecret);
  expect(
    JSON.stringify(
      queryClient
        .getMutationCache()
        .getAll()
        .map(({ state }) => state),
    ),
  ).not.toContain(credential.signingSecret);
  await act(async () => sectionRef.current!.create());
  expect(container.querySelector<HTMLInputElement>('input[id$="name"]')!.value).toBe('');
  expect(container.textContent).not.toContain(credential.signingSecret);
});

it('尚未保存的应用保留空凭据列表且不能打开创建命令', async () => {
  await renderSection(false);
  expect(container.querySelector('[aria-label="凭据列表"]')).toBeTruthy();
  await act(async () => sectionRef.current!.create());
  expect(container.querySelector('[aria-label="创建凭据"]')).toBeNull();
  expect(openApiPlatformApi.credentialCreate).not.toHaveBeenCalled();
});
