// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import OpenApiInvocationDetailPage from './OpenApiInvocationDetailPage';
import { openApiPlatformApi } from './api';
import type { OpenApiInvocationDetail } from './types';

const mocks = vi.hoisted(() => ({
  feedback: { success: vi.fn(), error: vi.fn(), fromError: vi.fn() },
  confirm: vi.fn(),
  writeText: vi.fn(),
}));
vi.mock('./api', () => ({ openApiPlatformApi: { invocationDetail: vi.fn() } }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => mocks.feedback,
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => mocks.confirm,
}));

const requestTime = '2026-12-02 10:00:00';
const requestBody = { categoryNumber: 'integration', secret: '******', sample: '<img src=x>' };
const responseBody = { code: 0, msg: '成功', data: { items: [{ number: 'test', name: '测试' }] } };
let detail: OpenApiInvocationDetail;
let container: HTMLDivElement;
let root: Root;
let client: QueryClient;
let clipboardDescriptor: PropertyDescriptor | undefined;

beforeEach(() => {
  vi.clearAllMocks();
  installJsdomBrowserStubs();
  // CodeMirror 在 jsdom 中保留真实只读编辑器；只补足浏览器布局测量接口。
  const createRange = document.createRange.bind(document);
  vi.spyOn(document, 'createRange').mockImplementation(() => {
    const range = createRange();
    range.getClientRects = () => [] as unknown as DOMRectList;
    range.getBoundingClientRect = () => new DOMRect();
    return range;
  });
  clipboardDescriptor = Object.getOwnPropertyDescriptor(navigator, 'clipboard');
  Object.defineProperty(navigator, 'clipboard', {
    configurable: true,
    value: { writeText: mocks.writeText },
  });
  mocks.writeText.mockResolvedValue(undefined);
  detail = {
    id: '193920000001',
    requestTime,
    applicationNumber: 'integration',
    operationKey: 'sys.basicData.items.queryByCategory',
    requestId: 'request-id',
    resultType: 'SUCCESS',
    resultCode: 0,
    durationMs: 115,
    requestBytes: 24,
    responseBytes: 64,
    requestBody: JSON.stringify(requestBody),
    responseBody: JSON.stringify(responseBody),
    requestBodyTruncated: false,
    responseBodyTruncated: false,
  };
  vi.mocked(openApiPlatformApi.invocationDetail).mockImplementation(async () => detail);
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  client.setQueryData(['current-user-permissions', 'sys:base:openapi-invocation'], ['*']);
});

afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  container.remove();
  if (clipboardDescriptor) Object.defineProperty(navigator, 'clipboard', clipboardDescriptor);
  else Reflect.deleteProperty(navigator, 'clipboard');
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

async function renderPage() {
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          <OpenApiInvocationDetailPage
            appNumber="base"
            componentKey="sys/base/openapi-invocation/detail"
            tabKey="invocation-detail"
            billId={detail.id}
            context={{ requestTime }}
            title="调用记录"
            active
          />
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
}

async function waitForPage(assertion: () => void) {
  await vi.waitFor(async () => {
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
    assertion();
  });
}

function button(label: string) {
  return [...container.querySelectorAll<HTMLButtonElement>('button')].find(
    (element) => element.textContent?.replace(/\s/g, '') === label,
  )!;
}

it('正文使用真实只读代码视图保留原文，复制内容与显示一致', async () => {
  await renderPage();
  await waitForPage(() => {
    expect(container.querySelector('[aria-label="请求数据（脱敏）"]')?.textContent).toContain(
      'categoryNumber',
    );
    expect(container.querySelector('[aria-label="返回数据（脱敏）"]')?.textContent).toContain(
      '测试',
    );
  });
  expect(openApiPlatformApi.invocationDetail).toHaveBeenCalledWith(detail.id, requestTime);
  const requestEditor = container.querySelector('[aria-label="请求数据（脱敏）"]')!;
  expect(requestEditor.getAttribute('contenteditable')).toBe('false');
  expect(requestEditor.textContent).toBe(detail.requestBody);
  expect(requestEditor.closest('.ant-form-item')).toBeNull();
  expect(container.querySelector('img[src="x"]')).toBeNull();
  await act(async () => button('复制请求数据').click());
  expect(mocks.writeText).toHaveBeenLastCalledWith(detail.requestBody);
  await act(async () => button('复制返回数据').click());
  expect(mocks.writeText).toHaveBeenLastCalledWith(detail.responseBody);
});

it('显示和复制完整保留大整数、高精度小数与指数形式', async () => {
  const exactRequest =
    '{\n  "externalId": 9007199254740993,\n  "amount": 0.12345678901234567890123456789,\n  "exponent": 1.2300e+30\n}';
  const exactResponse = '{"code":0,"data":{"amount":9876543210987654321.1234567890,"rate":1E-20}}';
  detail = { ...detail, requestBody: exactRequest, responseBody: exactResponse };
  await renderPage();
  await waitForPage(() =>
    expect(container.querySelector('[aria-label="请求数据（脱敏）"]')?.textContent).toContain(
      '9007199254740993',
    ),
  );
  const requestEditor = container.querySelector('[aria-label="请求数据（脱敏）"]')!;
  expect(
    [...requestEditor.querySelectorAll('.cm-line')].map((line) => line.textContent).join('\n'),
  ).toBe(exactRequest);
  expect(container.querySelector('[aria-label="返回数据（脱敏）"]')?.textContent).toBe(
    exactResponse,
  );
  await act(async () => button('复制请求数据').click());
  expect(mocks.writeText).toHaveBeenLastCalledWith(exactRequest);
  await act(async () => button('复制返回数据').click());
  expect(mocks.writeText).toHaveBeenLastCalledWith(exactResponse);
});

it('截断正文保留实际片段，无正文显示原因并禁用复制', async () => {
  detail = {
    ...detail,
    requestBody: '{"categoryNumber":"未结束',
    requestBodyTruncated: true,
    responseBody: null,
  };
  await renderPage();
  await waitForPage(() =>
    expect(container.querySelector('[aria-label="请求数据（脱敏）"]')?.textContent).toBe(
      detail.requestBody,
    ),
  );
  expect(container.textContent).toContain('请求正文已按 16 KiB 上限截断，当前内容不完整');
  expect(container.textContent).toContain('未采集正文（历史记录、未进入业务处理或无法安全采集）');
  expect(container.querySelector('[aria-label="返回数据（脱敏）"]')).toBeNull();
  expect(button('复制返回数据').disabled).toBe(true);
  await act(async () => button('复制请求数据').click());
  expect(mocks.writeText).toHaveBeenLastCalledWith(detail.requestBody);
});

it('详情加载失败可重试，恢复后显示服务端正文', async () => {
  vi.mocked(openApiPlatformApi.invocationDetail).mockRejectedValueOnce(
    new ApiError({ source: 'API', message: '无权访问调用记录', apiCode: 100403 }),
  );
  await renderPage();
  await waitForPage(() => expect(container.textContent).toContain('无权访问调用记录'));
  expect(container.querySelector<HTMLElement>('.sm-edit-body')?.hidden).toBe(true);
  expect(container.querySelector('[aria-label="请求数据（脱敏）"]')).toBeNull();
  await act(async () => button('重试').click());
  await waitForPage(() => {
    expect(container.querySelector<HTMLElement>('.sm-edit-body')?.hidden).toBe(false);
    expect(container.querySelector('[aria-label="返回数据（脱敏）"]')?.textContent).toContain(
      '测试',
    );
  });
  expect(openApiPlatformApi.invocationDetail).toHaveBeenCalledTimes(2);
  expect(openApiPlatformApi.invocationDetail).toHaveBeenLastCalledWith(detail.id, requestTime);
});
