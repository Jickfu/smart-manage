// @vitest-environment jsdom
import { EditorView } from '@codemirror/view';
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider, QueryObserver } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import OpenApiApplicationListPage from '../application/OpenApiApplicationListPage';
import OpenApiCatalogPage from './OpenApiCatalogPage';
import OpenApiCatalogTestPage from './OpenApiCatalogTestPage';
import { openApiPlatformApi } from '../api';
import { openApiQueryKeys } from '../queryKeys';
import { openApiApplicationAccess, openApiCatalogTestAccess } from '../permissions';
import type { OpenApiRelease } from '../types';

vi.mock('../api', () => ({
  openApiPlatformApi: {
    applicationEnable: vi.fn(),
    applicationList: vi.fn(),
    catalogHierarchy: vi.fn(),
    catalogList: vi.fn(),
    catalogApplications: vi.fn(),
    catalogStatus: vi.fn(),
    catalogDetail: vi.fn(),
    catalogTestApplications: vi.fn(),
    catalogTestExecute: vi.fn(),
  },
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ success: vi.fn(), fromError: vi.fn(), warning: vi.fn() }),
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm:
    () =>
    ({ onConfirm }: { onConfirm: () => Promise<void> }) =>
      onConfirm(),
}));

const detailKey = openApiQueryKeys.catalogDetail('1');
const applicationsKey = openApiQueryKeys.testApplications('1', 1);
const application = { id: 'first', version: 1, number: 'A', name: '原应用' };
const other = { id: 'other', version: 1, number: 'B', name: '其他应用' };
let client: QueryClient;
let root: Root;
let container: HTMLDivElement;
beforeEach(async () => {
  vi.clearAllMocks();
  installJsdomBrowserStubs();
  // 只替代 jsdom 缺失的文本尺寸测量，保留真实编辑器和引用选择器。
  const createRange = document.createRange.bind(document);
  vi.spyOn(document, 'createRange').mockImplementation(() => {
    const range = createRange();
    range.getClientRects = () => [] as unknown as DOMRectList;
    range.getBoundingClientRect = () => new DOMRect();
    return range;
  });
  client = new QueryClient({ defaultOptions: { queries: { staleTime: Infinity, retry: false } } });
  client.setQueryData(['current-user-permissions', openApiCatalogTestAccess.prefix], ['*']);
  client.setQueryData(['current-user-permissions', openApiApplicationAccess.prefix], ['*']);
  client.setQueryData(detailKey, {
    id: '1',
    testable: true,
    status: 'PUBLISHED',
    version: 1,
    registrationStatus: 'MATCHED',
  });
  client.setQueryData(applicationsKey, [application]);
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  await renderTrial();
});
async function renderTrial(withCatalog = false) {
  await act(async () =>
    root.render(
      <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
        <QueryClientProvider client={client}>
          <OpenApiCatalogTestPage
            appNumber="openapi"
            tabKey="test"
            title="试调"
            componentKey="test"
            active
            billId="1"
          />
          {withCatalog && (
            <OpenApiCatalogPage
              appNumber="openapi"
              tabKey="list"
              title="目录"
              componentKey="list"
              active
            />
          )}
        </QueryClientProvider>
      </ConfigProvider>,
    ),
  );
}
afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  container.remove();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});
const editor = (label: string) =>
  EditorView.findFromDOM(
    container.querySelector<HTMLElement>(`.cm-content[aria-label="${label}"]`)!,
  )!;
const applicationInput = () =>
  container.querySelector<HTMLInputElement>('.sm-ref-selector-trigger-input')!;
const execute = () =>
  [...container.querySelectorAll('button')].find(
    (button) => button.textContent?.replace(/\s/g, '') === '执行',
  )!;
async function retry() {
  const button = [...container.querySelectorAll('button')].find(
    (item) => item.textContent?.replace(/\s/g, '') === '重试',
  );
  expect(button).toBeDefined();
  await act(async () => button!.click());
  await flushUi();
}
async function inputRequest(value: string) {
  await act(async () => {
    const input = editor('请求 JSON');
    input.dispatch({ changes: { from: 0, to: input.state.doc.length, insert: value } });
  });
}
// 处理查询库的异步通知和真实引用弹框的下一帧挂载。
async function flushUi() {
  await act(async () => {
    await new Promise((resolve) => requestAnimationFrame(resolve));
  });
}

it('示例回填不会触发用户编辑，未修改的请求仍可跟随详情刷新', async () => {
  vi.mocked(openApiPlatformApi.catalogTestApplications).mockResolvedValue([application]);
  await act(async () => {
    client.setQueryData(detailKey, {
      id: '1',
      testable: true,
      status: 'PUBLISHED',
      version: 2,
      requestExample: '{"example":2}',
    });
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  await vi.waitFor(() =>
    expect(editor('请求 JSON').state.doc.toString()).toContain('"example": 2'),
  );
  expect(container.textContent).not.toContain('已发生变化');
});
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
    applicationVersion: 1,
    requestJson: '{"first":1}',
  });
  await vi.waitFor(() => expect(editor('响应数据').state.doc.toString()).toContain('原响应'));
  expect(editor('请求 JSON').state.doc.toString()).toBe('{"first":1}');
  await inputRequest('{"second":2}');
  expect(editor('响应数据').state.doc.toString()).not.toContain('原响应');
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
  expect(editor('请求 JSON').state.doc.toString()).toBe('{"second":2}');
});
it('切换只读状态后保留编辑器内容，执行失败仍可按页面显示的请求重试', async () => {
  const executeApi = vi.mocked(openApiPlatformApi.catalogTestExecute);
  executeApi
    .mockRejectedValueOnce(new Error('暂时失败'))
    .mockResolvedValue({ requestId: 'ok', durationMs: 2, response: { ok: true } });
  const request = '{"pageNum":3,"pageSize":2}';
  const original = editor('请求 JSON');
  await inputRequest(request);
  for (const index of [1, 2, 3]) {
    await act(async () => execute().click());
    await vi.waitFor(() => expect(execute().disabled).toBe(false));
    expect(editor('请求 JSON')).toBe(original);
    expect(original.state.doc.toString()).toBe(request);
    expect(executeApi).toHaveBeenNthCalledWith(
      index,
      expect.objectContaining({ requestJson: request }),
    );
  }
});
it('服务端发现应用版本已变化时刷新候选，名称不变也需要重新确认', async () => {
  vi.mocked(openApiPlatformApi.catalogTestExecute).mockRejectedValueOnce(
    new ApiError({ source: 'API', apiCode: 100409, message: '第三方应用已变化' }),
  );
  vi.mocked(openApiPlatformApi.catalogTestApplications).mockResolvedValue([
    { ...application, version: 2 },
  ]);
  await inputRequest('{"value":1}');
  await act(async () => execute().click());
  await flushUi();
  expect(openApiPlatformApi.catalogTestApplications).toHaveBeenCalledOnce();
  expect(applicationInput().value).toContain('原应用');
  expect(execute().disabled).toBe(true);
  expect(container.textContent).toContain('重新选择');
  expect(editor('请求 JSON').state.doc.toString()).toBe('{"value":1}');
});
it('同一应用更新后展示最新标识，保留请求，重新确认后才以新版本执行', async () => {
  const executeApi = vi.mocked(openApiPlatformApi.catalogTestExecute);
  executeApi.mockResolvedValue({ requestId: 'ok', durationMs: 2, response: { name: '旧响应' } });
  await inputRequest('{"value":1}');
  await act(async () => execute().click());
  await vi.waitFor(() => expect(editor('响应数据').state.doc.toString()).toContain('旧响应'));
  const renamed = { ...application, number: 'A-new', name: '新应用', version: 2 };
  vi.mocked(openApiPlatformApi.catalogTestApplications).mockResolvedValue([other, renamed]);
  await act(async () => {
    await client.invalidateQueries({ queryKey: openApiQueryKeys.applications() });
  });
  await flushUi();
  expect(applicationInput().value).toContain('A-new');
  expect(execute().disabled).toBe(true);
  expect(container.textContent).toContain('重新选择');
  expect(editor('响应数据').state.doc.toString()).not.toContain('旧响应');
  expect(editor('请求 JSON').state.doc.toString()).toBe('{"value":1}');
  await chooseApplication('新应用');
  await act(async () => execute().click());
  expect(executeApi).toHaveBeenLastCalledWith({
    releaseId: '1',
    applicationId: 'first',
    applicationVersion: 2,
    requestJson: '{"value":1}',
  });
});
async function chooseApplication(name: string) {
  await act(async () =>
    container.querySelector<HTMLButtonElement>('.sm-ref-selector-trigger-btn')!.click(),
  );
  await flushUi();
  const row = [...document.querySelectorAll('tbody tr')].find((item) =>
    item.textContent?.includes(name),
  )!;
  await act(async () => {
    row.dispatchEvent(new MouseEvent('dblclick', { bubbles: true }));
  });
  await vi.waitFor(() => expect(execute().disabled).toBe(false));
}
async function disableApplication() {
  vi.mocked(openApiPlatformApi.applicationList).mockResolvedValue({
    records: [
      {
        ...application,
        enabled: true,
        proxyUserId: '2',
        proxyOrgId: '3',
        authenticationType: 'HMAC_SHA256',
        encryptionAlgorithm: 'NONE',
        ipPolicyMode: 'DISABLED',
        createTime: '2026-01-01 00:00:00',
      },
    ],
    total: 1,
    pageSize: 20,
    pageNum: 1,
  });
  await runListCommand(OpenApiApplicationListPage, 'first', '停用');
  expect(openApiPlatformApi.applicationEnable).toHaveBeenCalledWith({
    id: 'first',
    version: 1,
    enabled: false,
  });
}

async function runListCommand(Page: typeof OpenApiApplicationListPage, id: string, label: string) {
  const panel = document.createElement('div');
  document.body.append(panel);
  const listRoot = createRoot(panel);
  try {
    await act(async () =>
      listRoot.render(
        <QueryClientProvider client={client}>
          <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
            <Page appNumber="openapi" tabKey="list" title="应用" componentKey="list" active />
          </ConfigProvider>
        </QueryClientProvider>,
      ),
    );
    const checkbox = () =>
      panel.querySelector<HTMLInputElement>(`tr[data-row-key="${id}"] input[type="checkbox"]`);
    await vi.waitFor(() => expect(checkbox()).not.toBeNull());
    if (label !== '刷新') await act(async () => checkbox()!.click());
    await act(async () =>
      [...panel.querySelectorAll('button')]
        .find((button) => button.textContent?.replace(/\s/g, '') === label)!
        .click(),
    );
    await flushUi();
  } finally {
    await act(async () => listRoot.unmount());
    panel.remove();
  }
}

it('同一工作台停用应用后撤下试调结果，不将请求转给其他候选', async () => {
  client.setQueryData(openApiQueryKeys.homeApplications(), { enabled: 2 });
  client.setQueryData(openApiQueryKeys.homeCatalog(), { published: 1 });
  vi.mocked(openApiPlatformApi.catalogTestApplications).mockResolvedValue([other]);
  vi.mocked(openApiPlatformApi.catalogTestExecute).mockResolvedValue({
    requestId: 'ok',
    durationMs: 2,
    response: { name: '旧响应' },
  });
  await inputRequest('{"value":2}');
  await act(async () => execute().click());
  await vi.waitFor(() => expect(editor('响应数据').state.doc.toString()).toContain('旧响应'));
  await disableApplication();
  expect(client.getQueryState(openApiQueryKeys.homeApplications())?.isInvalidated).toBe(true);
  expect(client.getQueryState(openApiQueryKeys.homeCatalog())?.isInvalidated).toBe(false);
  expect(openApiPlatformApi.catalogTestApplications).toHaveBeenCalledOnce();
  expect(applicationInput().value).toBe('');
  expect(execute().disabled).toBe(true);
  expect(editor('响应数据').state.doc.toString()).not.toContain('旧响应');
  expect(editor('请求 JSON').state.doc.toString()).toBe('{"value":2}');
  await act(async () => {
    client.setQueryData(applicationsKey, [application]);
  });
  await flushUi();
  expect(editor('响应数据').state.doc.toString()).not.toContain('旧响应');
});

async function renderPendingCandidates(nextCandidates: (typeof application)[]) {
  await act(async () => root.render(null));
  client.removeQueries({ queryKey: applicationsKey });
  let resolveInitial!: (records: (typeof application)[]) => void;
  const initial = new Promise<(typeof application)[]>((resolve) => {
    resolveInitial = resolve;
  });
  const candidates = vi
    .mocked(openApiPlatformApi.catalogTestApplications)
    .mockReturnValueOnce(initial)
    .mockResolvedValue(nextCandidates);
  await renderTrial();
  expect(candidates).toHaveBeenCalledOnce();
  return { candidates, resolveInitial };
}

it('首次读取候选期间停用应用，迟到的旧候选不能恢复已经停用的应用', async () => {
  const { candidates, resolveInitial } = await renderPendingCandidates([other]);
  await disableApplication();
  resolveInitial([application, other]);
  await flushUi();
  expect(candidates).toHaveBeenCalledTimes(2);
  expect(applicationInput().value).toContain('其他应用');
  expect(client.getQueryData(applicationsKey)).toEqual([other]);
});

function mockCatalog(status: OpenApiRelease['status'] = 'PUBLISHED') {
  let release: OpenApiRelease = {
    id: '1',
    version: status === 'PUBLISHED' ? 1 : 2,
    status,
    testable: true,
    registered: true,
    registrationStatus: 'MATCHED',
    systemPreset: true,
    name: '演示',
    apiNumber: 'demo',
    apiVersion: 'v1',
    operationKey: 'demo',
    httpMethod: 'POST',
    path: '/demo',
    domainKey: 'sys',
    domainName: '系统',
    applicationKey: 'base',
    applicationName: '基础',
    featureKey: 'demo',
    featureName: '演示',
    requestSchema: '{}',
    responseSchema: '{}',
  };
  vi.mocked(openApiPlatformApi.catalogHierarchy).mockResolvedValue([]);
  vi.mocked(openApiPlatformApi.catalogApplications).mockResolvedValue([]);
  const page = () => ({ records: [release], total: 1, pageNum: 1, pageSize: 20 });
  vi.mocked(openApiPlatformApi.catalogList).mockImplementation(async () => page());
  vi.mocked(openApiPlatformApi.catalogDetail).mockImplementation(async () => release);
  vi.mocked(openApiPlatformApi.catalogStatus).mockImplementation(async ({ status }) => {
    release = { ...release, status, version: release.version + 1 };
  });
  return page;
}

it('代码注册变化但数据库版本未变时，刷新目录也要撤下试调入口和旧响应', async () => {
  const page = mockCatalog();
  const release = page().records[0]!;
  vi.mocked(openApiPlatformApi.catalogTestExecute).mockResolvedValue({
    requestId: 'ok',
    durationMs: 2,
    response: { name: '旧响应' },
  });
  await inputRequest('{"draft":1}');
  await act(async () => execute().click());
  await vi.waitFor(() => expect(editor('响应数据').state.doc.toString()).toContain('旧响应'));
  release.registrationStatus = 'MISMATCH';
  release.registrationReason = '请求路径与代码注册不一致';
  release.registered = false;
  release.testable = false;
  await runListCommand(OpenApiCatalogPage, '1', '刷新');
  expect(openApiPlatformApi.catalogDetail).toHaveBeenCalledOnce();
  expect(container.textContent).toContain(release.registrationReason);
  expect(execute().disabled).toBe(true);
  expect(editor('响应数据').state.doc.toString()).not.toContain('旧响应');
  expect(editor('请求 JSON').state.doc.toString()).toBe('{"draft":1}');
});

it.each(['下线版本', '停用'])('%s 完成后，首次返回的旧应用详情不能覆盖新状态', async (command) => {
  let finishOld!: (value: string) => void;
  const old = new Promise<string>((resolve) => {
    finishOld = resolve;
  });
  const read = vi.fn<() => Promise<string>>().mockReturnValueOnce(old).mockResolvedValue('最新');
  const key = openApiQueryKeys.applicationDetail('first');
  const observer = new QueryObserver(client, { queryKey: key, queryFn: read });
  const unsubscribe = observer.subscribe(() => {});
  try {
    expect(read).toHaveBeenCalledOnce();
    if (command === '下线版本') {
      mockCatalog();
      await runListCommand(OpenApiCatalogPage, '1', command);
    } else {
      await disableApplication();
    }
    finishOld('变更前');
    await flushUi();
    expect(read).toHaveBeenCalledTimes(2);
    expect(client.getQueryData(key)).toBe('最新');
  } finally {
    unsubscribe();
  }
});

it('未注册的已发布版本仍可下线，影响范围查询失败时不提交，重试成功后才能下线', async () => {
  client.setQueryData(openApiQueryKeys.homeCatalog(), { published: 1 });
  client.setQueryData(openApiQueryKeys.homeApplications(), { enabled: 2 });
  const page = mockCatalog();
  Object.assign(page().records[0]!, {
    registrationStatus: 'MISSING',
    registered: false,
    testable: false,
  });
  vi.mocked(openApiPlatformApi.catalogApplications)
    .mockRejectedValueOnce(new Error('授权查询失败'))
    .mockResolvedValue([{ ...application, enabled: true }]);
  await runListCommand(OpenApiCatalogPage, '1', '下线版本');
  expect(openApiPlatformApi.catalogApplications).toHaveBeenCalledWith('1', expect.anything());
  expect(openApiPlatformApi.catalogStatus).not.toHaveBeenCalled();
  expect(client.getQueryState(openApiQueryKeys.homeCatalog())?.isInvalidated).toBe(false);
  await runListCommand(OpenApiCatalogPage, '1', '下线版本');
  expect(openApiPlatformApi.catalogStatus).toHaveBeenCalledWith({
    id: '1',
    version: 1,
    status: 'OFFLINE',
  });
  expect(client.getQueryState(openApiQueryKeys.homeCatalog())?.isInvalidated).toBe(true);
  expect(client.getQueryState(openApiQueryKeys.homeApplications())?.isInvalidated).toBe(false);
  await runListCommand(OpenApiCatalogPage, '1', '发布版本');
  expect(openApiPlatformApi.catalogStatus).toHaveBeenCalledTimes(1);
});

it('下线的试调页不参与应用保存后的候选刷新，重新发布时恢复查询', async () => {
  mockCatalog();
  const candidates = vi
    .mocked(openApiPlatformApi.catalogTestApplications)
    .mockRejectedValue(
      new ApiError({ source: 'API', apiCode: 100404, message: 'API 版本尚未发布' }),
    );
  await inputRequest('{"value":3}');
  await runListCommand(OpenApiCatalogPage, '1', '下线版本');
  await act(async () => client.invalidateQueries({ queryKey: openApiQueryKeys.applications() }));
  expect(candidates).not.toHaveBeenCalled();
  expect(container.textContent).toContain('当前 API 版本暂不可试调');
  expect(applicationInput().value).toBe('');
  expect(execute().disabled).toBe(true);
  candidates.mockResolvedValue([application]);
  await runListCommand(OpenApiCatalogPage, '1', '发布版本');
  await vi.waitFor(() => expect(execute().disabled).toBe(false));
  expect(candidates).toHaveBeenCalledOnce();
  expect(editor('请求 JSON').state.doc.toString()).toBe('{"value":3}');
  expect(container.textContent).toContain('请核对第三方应用和请求内容后再执行');
});

it('手动刷新目录只在发布记录变化后更新已打开的试调，保留草稿并核对原应用', async () => {
  mockCatalog();
  vi.mocked(openApiPlatformApi.catalogTestApplications).mockResolvedValue([other]);
  vi.mocked(openApiPlatformApi.catalogTestExecute).mockResolvedValue({
    requestId: 'ok',
    durationMs: 2,
    response: { name: '旧响应' },
  });
  await inputRequest('{"draft":1}');
  await act(async () => execute().click());
  await vi.waitFor(() => expect(editor('响应数据').state.doc.toString()).toContain('旧响应'));
  await runListCommand(OpenApiCatalogPage, '1', '刷新');
  expect(openApiPlatformApi.catalogDetail).not.toHaveBeenCalled();
  expect(editor('响应数据').state.doc.toString()).toContain('旧响应');

  // 只修改模拟服务端记录，当前工作台通过手动刷新发现变化。
  await openApiPlatformApi.catalogStatus({ id: '1', version: 1, status: 'OFFLINE' });
  await runListCommand(OpenApiCatalogPage, '1', '刷新');
  expect(container.textContent).toContain('当前 API 版本暂不可试调');
  expect(execute().disabled).toBe(true);
  expect(editor('响应数据').state.doc.toString()).not.toContain('旧响应');
  expect(openApiPlatformApi.catalogTestApplications).not.toHaveBeenCalled();

  await openApiPlatformApi.catalogStatus({ id: '1', version: 2, status: 'PUBLISHED' });
  await runListCommand(OpenApiCatalogPage, '1', '刷新');
  await vi.waitFor(() => expect(container.textContent).toContain('所选应用已不可用'));
  expect(openApiPlatformApi.catalogTestApplications).toHaveBeenCalledOnce();
  expect(applicationInput().value).toBe('');
  expect(execute().disabled).toBe(true);
  expect(editor('请求 JSON').state.doc.toString()).toBe('{"draft":1}');
});

async function searchCatalog(keyword: string) {
  const input = container.querySelector<HTMLInputElement>('.sm-list-filter-search input')!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, keyword);
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
  await act(async () => {
    input.dispatchEvent(
      new KeyboardEvent('keydown', { bubbles: true, key: 'Enter', code: 'Enter' }),
    );
  });
}

it.each(['搜索先返回', '刷新先返回'])(
  '目录刷新中切换搜索范围，%s时仍只核对原页变化',
  async (order) => {
    const page = mockCatalog();
    await renderTrial(true);
    await vi.waitFor(() => expect(container.querySelector('tr[data-row-key="1"]')).not.toBeNull());
    // 搜索无匹配不代表原记录消失。只有原页刷新确实移除了该记录才须重新核对。
    const searchFirst = order === '搜索先返回';
    if (!searchFirst)
      await openApiPlatformApi.catalogStatus({ id: '1', version: 1, status: 'OFFLINE' });
    const empty = { ...page(), total: 0, records: [] };
    let finishRefresh!: () => void;
    let finishSearch!: () => void;
    const refresh = new Promise<void>((resolve) => {
      finishRefresh = resolve;
    });
    const search = new Promise<void>((resolve) => {
      finishSearch = resolve;
    });
    vi.mocked(openApiPlatformApi.catalogList)
      .mockReturnValueOnce(refresh.then(() => (searchFirst ? page() : empty)))
      .mockReturnValueOnce(search.then(() => empty));
    await act(async () =>
      [...container.querySelectorAll('button')]
        .find((button) => button.textContent?.replace(/\s/g, '') === '刷新')!
        .click(),
    );
    await searchCatalog('其他');
    const steps = searchFirst ? [finishSearch, finishRefresh] : [finishRefresh, finishSearch];
    for (const finish of steps) {
      await act(async () => finish());
      await flushUi();
    }
    expect(openApiPlatformApi.catalogDetail).toHaveBeenCalledTimes(searchFirst ? 0 : 1);
    expect(execute().disabled).toBe(!searchFirst);
  },
);

it('目录查询失败后重试成功也同步试调页的下线状态', async () => {
  mockCatalog('OFFLINE');
  vi.mocked(openApiPlatformApi.catalogList).mockRejectedValueOnce(new Error('目录读取失败'));
  await renderTrial(true);
  await vi.waitFor(() => expect(container.textContent).toContain('重试'));
  await retry();
  await vi.waitFor(() => expect(container.textContent).toContain('当前 API 版本暂不可试调'));
  expect(execute().disabled).toBe(true);
});

it('其他工作台下线后，本地重新发布也要重新核对试调应用', async () => {
  mockCatalog('OFFLINE');
  const candidates = vi
    .mocked(openApiPlatformApi.catalogTestApplications)
    .mockResolvedValue([other]);
  const executeApi = vi.mocked(openApiPlatformApi.catalogTestExecute).mockResolvedValue({
    requestId: 'ok',
    durationMs: 2,
    response: { name: '旧响应' },
  });
  await act(async () => execute().click());
  await vi.waitFor(() => expect(editor('响应数据').state.doc.toString()).toContain('旧响应'));
  await runListCommand(OpenApiCatalogPage, '1', '发布版本');
  await vi.waitFor(() => expect(candidates).toHaveBeenCalledOnce());
  expect(applicationInput().value).toBe('');
  expect(execute().disabled).toBe(true);
  expect(editor('响应数据').state.doc.toString()).not.toContain('旧响应');
  await act(async () => execute().click());
  expect(executeApi).toHaveBeenCalledOnce();
});

it('发布后详情刷新失败可重试，草稿首次取得候选时须显式选择应用', async () => {
  mockCatalog();
  const { candidates, resolveInitial } = await renderPendingCandidates([application]);
  await runListCommand(OpenApiCatalogPage, '1', '下线版本');
  await inputRequest('{"draft":1}');
  vi.mocked(openApiPlatformApi.catalogDetail).mockRejectedValueOnce(
    new ApiError({ source: 'NETWORK', message: '详情读取失败' }),
  );
  await runListCommand(OpenApiCatalogPage, '1', '发布版本');
  expect(execute().disabled).toBe(true);
  expect(candidates).toHaveBeenCalledOnce();
  await retry();
  await vi.waitFor(() => expect(candidates).toHaveBeenCalledTimes(2));
  resolveInitial([other]);
  await flushUi();
  expect(applicationInput().value).toBe('');
  expect(container.textContent).toContain('请选择执行身份对应的第三方应用');
  expect(execute().disabled).toBe(true);
  expect(editor('请求 JSON').state.doc.toString()).toBe('{"draft":1}');
  await chooseApplication('原应用');
  const executeApi = vi
    .mocked(openApiPlatformApi.catalogTestExecute)
    .mockResolvedValue({ requestId: 'ok', durationMs: 2, response: {} });
  await act(async () => execute().click());
  expect(executeApi).toHaveBeenCalledWith({
    releaseId: '1',
    applicationId: 'first',
    applicationVersion: 1,
    requestJson: '{"draft":1}',
  });
});

it.each(['应用停用', '版本冲突'])(
  '%s后候选刷新失败，保留草稿并阻断旧身份直到重试成功',
  async (scenario) => {
    const candidates = vi
      .mocked(openApiPlatformApi.catalogTestApplications)
      .mockRejectedValueOnce(new ApiError({ source: 'NETWORK', message: '候选读取失败' }))
      .mockResolvedValue([{ ...application, version: 2 }]);
    const executeApi = vi
      .mocked(openApiPlatformApi.catalogTestExecute)
      .mockResolvedValueOnce({ requestId: 'ok', durationMs: 4, response: { name: '旧响应' } });
    await inputRequest('{"value":4}');
    await act(async () => execute().click());
    await vi.waitFor(() => expect(editor('响应数据').state.doc.toString()).toContain('旧响应'));
    if (scenario === '应用停用') {
      await disableApplication();
    } else {
      executeApi.mockRejectedValueOnce(
        new ApiError({ source: 'API', apiCode: 100409, message: '第三方应用已变化' }),
      );
      await act(async () => execute().click());
    }
    await flushUi();
    expect(candidates).toHaveBeenCalledOnce();
    expect(execute().disabled).toBe(true);
    expect(applicationInput().value).toBe('');
    expect(editor('响应数据').state.doc.toString()).not.toContain('旧响应');
    await retry();
    expect(candidates).toHaveBeenCalledTimes(2);
    expect(editor('请求 JSON').state.doc.toString()).toBe('{"value":4}');
    expect(container.textContent).toContain('重新选择');
    expect(execute().disabled).toBe(true);
  },
);
