// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import OpenApiCatalogTestPage from './OpenApiCatalogTestPage';
import { openApiPlatformApi } from './api';
import { openApiQueryKeys } from './queryKeys';
import { openApiCatalogTestAccess } from './permissions';

vi.mock('./api', () => ({
  openApiPlatformApi: {
    catalogDetail: vi.fn(),
    catalogTestApplications: vi.fn(),
    catalogTestExecute: vi.fn(),
  },
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ success: vi.fn(), fromError: vi.fn(), warning: vi.fn() }),
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));
vi.mock('@/domain/common/component/RefSelector', () => ({
  default: ({ value }: { value?: { name: string } }) => <span>{value?.name}</span>,
}));
vi.mock('@/domain/common/component/JsonCodeEditor', () => ({
  default: ({
    ariaLabel,
    value,
    onChange,
    readOnly,
  }: {
    ariaLabel: string;
    value?: string;
    onChange?: (value: string) => void;
    readOnly: boolean;
  }) => (
    <textarea
      aria-label={ariaLabel}
      readOnly={readOnly}
      value={value ?? ''}
      onChange={(event) => onChange?.(event.target.value)}
    />
  ),
}));

const detailKey = openApiQueryKeys.catalogDetail('1');
const applicationsKey = [...detailKey, 'test-applications'];
const application = { id: 'first', number: 'A', name: '原应用' };
const other = { id: 'other', number: 'B', name: '其他应用' };
let client: QueryClient;
let root: Root;
let container: HTMLDivElement;
beforeEach(async () => {
  vi.clearAllMocks();
  installJsdomBrowserStubs();
  client = new QueryClient({ defaultOptions: { queries: { staleTime: Infinity, retry: false } } });
  client.setQueryData(['current-user-permissions', openApiCatalogTestAccess.prefix], ['*']);
  client.setQueryData(detailKey, { id: '1', testable: true, status: 'PUBLISHED', version: 1 });
  client.setQueryData(applicationsKey, [application]);
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  await act(async () =>
    root.render(
      <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
        <QueryClientProvider client={client}>
          <OpenApiCatalogTestPage
            appNumber="base"
            tabKey="test"
            title="试调"
            componentKey="test"
            active
            billId="1"
          />
        </QueryClientProvider>
      </ConfigProvider>,
    ),
  );
});
afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  container.remove();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});
const editor = (label: string) =>
  container.querySelector<HTMLTextAreaElement>(`textarea[aria-label="${label}"]`)!;
const execute = () =>
  [...container.querySelectorAll('button')].find(
    (button) => button.textContent?.replace(/\s/g, '') === '执行',
  )!;
async function inputRequest(value: string) {
  await act(async () => {
    const input = editor('请求 JSON');
    Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value')!.set!.call(
      input,
      value,
    );
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
}

it('试调保留请求和发起应用，修改后清除响应，候选撤销后不再发起调用', async () => {
  const executeApi = vi.mocked(openApiPlatformApi.catalogTestExecute);
  executeApi.mockResolvedValue({
    requestId: 'result',
    durationMs: 12,
    response: { name: '原响应' },
  });
  await inputRequest('{"first":1}');
  await act(async () => {
    client.setQueryData(applicationsKey, [other, application]);
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  await act(async () => execute().click());
  expect(executeApi).toHaveBeenCalledWith({
    releaseId: '1',
    applicationId: 'first',
    requestJson: '{"first":1}',
  });
  await vi.waitFor(() => expect(editor('响应数据').value).toContain('原响应'));
  expect(editor('请求 JSON').value).toBe('{"first":1}');
  await inputRequest('{"second":2}');
  expect(editor('响应数据').value).not.toContain('原响应');
  await act(async () => {
    client.setQueryData(applicationsKey, [other]);
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  await act(async () => execute().click());
  expect(executeApi).toHaveBeenCalledOnce();
  await act(async () => {
    client.setQueryData(applicationsKey, []);
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(execute().disabled).toBe(true);
  expect(container.textContent).toContain('暂无已启用且获授权的第三方应用');
  expect(editor('请求 JSON').value).toBe('{"second":2}');
});
