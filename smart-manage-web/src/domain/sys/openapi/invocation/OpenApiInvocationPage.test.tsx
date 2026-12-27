// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { registerPageRegistrationModules } from '@/domain/common/registry/componentRegistry';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { OperationType } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import OpenApiInvocationPage from './OpenApiInvocationPage';
import registrations from '../pageRegistration';
import { openApiPlatformApi } from '../api';
import type { OpenApiInvocation } from '../types';

vi.mock('../api', () => ({
  openApiPlatformApi: { invocationList: vi.fn(), invocationStats: vi.fn() },
}));
registerPageRegistrationModules([registrations]);

const invocation: OpenApiInvocation = {
  id: '193920000001',
  requestTime: '2026-12-02 10:00:00',
  applicationNumber: 'integration',
  credentialKeyId: 'credential-id',
  operationKey: 'sys.basicData.items.queryByCategory',
  requestId: 'request-id',
  traceId: 'trace-id',
  resultType: 'BUSINESS_FAILED',
  resultCode: 100400,
  durationMs: 115,
  requestBytes: 24,
  responseBytes: 64,
};
let container: HTMLDivElement;
let root: Root;
let client: QueryClient;

beforeEach(() => {
  vi.clearAllMocks();
  vi.useFakeTimers({ toFake: ['Date'] });
  vi.setSystemTime(new Date('2026-12-31T16:00:00Z'));
  installJsdomBrowserStubs();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  client.setQueryData(['current-user-permissions', 'sys:openapi:invocation'], ['*']);
  vi.mocked(openApiPlatformApi.invocationList).mockResolvedValue({
    records: [invocation],
    total: 1,
    pageNum: 1,
    pageSize: 20,
  });
  vi.mocked(openApiPlatformApi.invocationStats).mockResolvedValue({
    summary: { total_count: 24, success_count: 13, average_duration_ms: 115, application_count: 1 },
    operations: [],
  });
});

afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  vi.useRealTimers();
  container.remove();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

async function renderPage(context?: Record<string, string>, active = false) {
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          <OpenApiInvocationPage
            appNumber="openapi"
            componentKey="sys/openapi/invocation"
            tabKey="invocation-list"
            title="调用监控"
            active={active}
            context={context}
          />
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
  await vi.waitFor(async () => {
    // 等待 Query 的异步通知实际更新表格，避免依赖机器负载下的固定延时。
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
    expect(client.isFetching()).toBe(0);
    expect(container.querySelector('.sm-list-table-content tbody')?.textContent).toContain(
      invocation.requestTime,
    );
  });
}

it('关联跳转首查即按稳定标识过滤，清除范围保留时间，显式重开才重置范围', async () => {
  const application = {
    applicationId: '9000000000000000077',
    scopeLabel: '示例系统（ERP）',
    revision: 'first',
  };
  const list = vi.mocked(openApiPlatformApi.invocationList);
  await renderPage(application);
  const initial = list.mock.calls[0]![0];
  expect(initial).toMatchObject({ applicationId: application.applicationId, pageNum: 1 });
  expect(initial).not.toHaveProperty('scopeLabel');
  expect(initial.filters).toContain('requestTime');
  const scopeTag = [...container.querySelectorAll('.sm-list-filter-summary-tag')].find((tag) =>
    tag.textContent?.includes('第三方应用：示例系统（ERP）'),
  )!;
  await act(async () => scopeTag.querySelector<HTMLElement>('.ant-tag-close-icon')!.click());
  await renderPage(application, true);
  expect(list.mock.lastCall![0]).not.toHaveProperty('applicationId');
  expect(list.mock.lastCall![0].filters).toEqual(initial.filters);
  await renderPage({ ...application, revision: 'second' });
  expect(list.mock.lastCall![0].applicationId).toBe(application.applicationId);
  await renderPage({ operationKey: 'query.v1', scopeLabel: '资料查询 v1', revision: 'third' });
  expect(list.mock.lastCall![0]).toMatchObject({ operationKey: 'query.v1', pageNum: 1 });
  expect(list.mock.lastCall![0]).not.toHaveProperty('applicationId');
  expect(container.textContent).toContain('API：资料查询 v1');
  expect(container.textContent).toContain('全局近 24 小时调用');
  await act(async () => container.querySelector<HTMLElement>('.sm-list-filter-toggle')!.click());
  const expanded = container.querySelector('.sm-list-filter-panel')!;
  expect(expanded.textContent).toContain('API：资料查询 v1');
  await act(async () =>
    expanded.querySelector<HTMLElement>('.sm-openapi-scope .ant-tag-close-icon')!.click(),
  );
  expect(list.mock.lastCall![0]).not.toHaveProperty('operationKey');
});

it('统计失败不影响浏览调用记录，区域重试只重新加载统计', async () => {
  vi.mocked(openApiPlatformApi.invocationStats).mockRejectedValueOnce(new Error('network'));
  await renderPage();
  expect(container.textContent).toContain('全局统计加载失败');
  const retry = [...container.querySelectorAll('button')].find(
    (button) => button.textContent === '重试统计',
  )!;
  await act(async () => retry.click());
  await vi.waitFor(async () => {
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
    expect(container.textContent).toContain('全局近 24 小时调用：24');
  });
  expect(openApiPlatformApi.invocationList).toHaveBeenCalledOnce();
  expect(openApiPlatformApi.invocationStats).toHaveBeenCalledTimes(2);
});

it('统计独立显示在表格说明行，记录入口保留分区时间并打开只读页签', async () => {
  const openTab = vi.spyOn(useWorkbenchStore.getState(), 'addContentTab').mockReturnValue('opened');
  await renderPage();
  expect(container.querySelector('.sm-list-toolbar')?.textContent).not.toContain('近 24 小时');
  expect(
    container.querySelector('.sm-list-table-content > .sm-page-notice')?.textContent,
  ).toContain('近 24 小时调用：24');
  const recordLink = [...container.querySelectorAll('button')].find(
    (button) => button.textContent === invocation.requestTime,
  )!;
  await act(async () => recordLink.click());
  expect(openTab).toHaveBeenCalledWith(
    'openapi',
    expect.objectContaining({
      componentKey: componentKeys.openApiInvocationDetail,
      billId: invocation.id,
      operationType: OperationType.VIEW,
      context: { requestTime: invocation.requestTime },
    }),
  );
});

it('快速搜索提交完整请求标识，保留独立的统计口径', async () => {
  await renderPage();
  const input = container.querySelector<HTMLInputElement>('.sm-list-filter-search input')!;
  expect(input.placeholder).toContain('Request ID');
  expect(input.placeholder).toContain('Trace ID');
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
      input,
      'trace-id',
    );
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
  await act(async () => {
    input.dispatchEvent(
      new KeyboardEvent('keydown', { bubbles: true, key: 'Enter', code: 'Enter' }),
    );
  });
  expect(openApiPlatformApi.invocationList).toHaveBeenLastCalledWith(
    expect.objectContaining({ keyword: 'trace-id', pageNum: 1 }),
  );
  expect(openApiPlatformApi.invocationStats).toHaveBeenCalledTimes(1);
});

it('结果列过滤发送服务端条件，并能从摘要移除', async () => {
  await renderPage();
  const timeRange = {
    field: 'requestTime',
    type: 'date',
    operator: 'BETWEEN',
    values: ['2026-12-03', '2027-01-01'],
  };
  expect(openApiPlatformApi.invocationList).toHaveBeenLastCalledWith(
    expect.objectContaining({ filters: JSON.stringify([timeRange]) }),
  );
  const resultHeader = [...container.querySelectorAll('.ant-table-header th')].find(
    (header) => header.textContent === '结果',
  )!;
  await act(async () =>
    resultHeader.querySelector<HTMLElement>('.ant-table-filter-trigger')!.click(),
  );
  const popup = document.querySelector('.sm-list-column-filter')!;
  const failure = [...popup.querySelectorAll('label')].find(
    (label) => label.textContent === '业务失败',
  )!;
  await act(async () => failure.querySelector<HTMLInputElement>('input')!.click());
  await act(async () =>
    [...popup.querySelectorAll('button')]
      .find((button) => button.textContent?.replace(/\s/g, '') === '确定')!
      .click(),
  );
  expect(openApiPlatformApi.invocationList).toHaveBeenLastCalledWith(
    expect.objectContaining({
      filters: JSON.stringify([
        timeRange,
        { field: 'resultType', type: 'enum', operator: 'IN', values: ['BUSINESS_FAILED'] },
      ]),
    }),
  );
  expect(container.textContent).toContain('结果：业务失败');
  const resultTag = [...container.querySelectorAll('.sm-list-filter-summary-tag')].find((tag) =>
    tag.textContent?.includes('结果：业务失败'),
  )!;
  await act(async () => resultTag.querySelector<HTMLElement>('.ant-tag-close-icon')!.click());
  expect(openApiPlatformApi.invocationList).toHaveBeenLastCalledWith(
    expect.objectContaining({ filters: JSON.stringify([timeRange]) }),
  );
  await act(async () =>
    container
      .querySelector<HTMLElement>('.sm-list-filter-summary-tag .ant-tag-close-icon')!
      .click(),
  );
  expect(openApiPlatformApi.invocationList).toHaveBeenLastCalledWith(
    expect.objectContaining({ filters: undefined }),
  );
});
