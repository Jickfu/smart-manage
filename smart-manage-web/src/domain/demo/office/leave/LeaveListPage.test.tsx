// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import { EXPORT_LIMIT } from '@/domain/common/dataExchange/exportLimit';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { billPushKeys } from '@/domain/sys/development/billConversion/runtime/queryKeys';
import { leaveAccess } from './permissions';
import LeaveListPage from './LeaveListPage';

const mocks = vi.hoisted(() => ({
  confirm: vi.fn(),
  remove: vi.fn(),
  feedback: { success: vi.fn(), error: vi.fn(), warning: vi.fn() },
  page: 1,
  total: 6,
  version: 1,
  updatedAt: 0,
  installed: false,
}));
vi.mock('@/domain/common/registry/domainExtensions', () => ({
  getDomainViewActions: () =>
    mocks.installed ? [{ key: 'workflow', label: '查看流程图' }] : undefined,
}));
vi.mock('./api', () => ({ leaveApi: { delete: mocks.remove } }));
vi.mock('@/stores/user', () => ({
  useUserStore: (select: (state: { userInfo: { id: string; currentOrgId: string } }) => unknown) =>
    select({ userInfo: { id: '7', currentOrgId: '2' } }),
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => mocks.confirm,
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => mocks.feedback,
}));
vi.mock('@/domain/common/page/list/useListPageQuery', () => ({
  useListPageQuery: () => ({
    selectionScope: { key: 'all', total: mocks.total, updatedAt: mocks.updatedAt, blocked: false },
    records: [
      {
        id: String(mocks.page),
        orgId: '2',
        number: `LV-${mocks.page}`,
        version: mocks.version,
        billStatus: 'A',
        applicantId: '7',
      },
      { id: 'other', number: 'LV-OTHER', billStatus: 'A', applicantId: '8', orgId: '3' },
      {
        id: 'returned',
        orgId: '2',
        number: 'LV-RETURNED',
        billStatus: 'A',
        applicantId: '7',
        currentInstanceId: '100',
      },
    ],
    pageNum: mocks.page,
    total: mocks.total,
    pageSize: 3,
    query: { isEnabled: true, isPending: false },
  }),
}));

let client: QueryClient;
let container: HTMLDivElement;
let root: ReturnType<typeof createRoot>;
beforeEach(() => {
  vi.clearAllMocks();
  mocks.installed = false;
  mocks.total = 6;
  installJsdomBrowserStubs();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  client = new QueryClient({ defaultOptions: { queries: { staleTime: Infinity } } });
  client.setQueryData(['current-user-permissions', leaveAccess.prefix], ['*']);
});
afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  container.remove();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});
async function renderPage(page: number, version: number) {
  mocks.page = page;
  mocks.version = version;
  mocks.updatedAt += 1;
  await act(async () =>
    root.render(
      <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
        <QueryClientProvider client={client}>
          <LeaveListPage
            appNumber="office"
            tabKey="list"
            componentKey="list"
            title="请假申请"
            active
          />
        </QueryClientProvider>
      </ConfigProvider>,
    ),
  );
}
function checkbox(id: string) {
  return container.querySelector<HTMLInputElement>(`tr[data-row-key="${id}"] input`)!;
}
function exportMenu() {
  return container.querySelector<HTMLButtonElement>('button[aria-label="更多导出方式"]')!;
}
async function confirmDelete() {
  const remove = [...container.querySelectorAll('button')].find(
    (button) => button.textContent?.replace(/\s/g, '') === '删除',
  );
  await act(async () => remove!.click());
  return mocks.confirm.mock.lastCall![0];
}
it('他人及退回的暂存单不可选，没有详情权时只展示单号', async () => {
  mocks.installed = true;
  client.setQueryData(
    ['current-user-permissions', leaveAccess.prefix],
    [leaveAccess.permissions.list, leaveAccess.permissions.delete],
  );
  await renderPage(1, 11);
  expect(checkbox('other').disabled).toBe(true);
  expect(checkbox('returned').disabled).toBe(true);
  expect(checkbox('1').disabled).toBe(false);
  expect(container.querySelector('tr[data-row-key="1"] button')).toBeNull();
  expect(container.textContent).not.toContain('查看流程图');
  expect(container.textContent).not.toContain('上下游');
});
it('列表权收回时隐藏旧单据并清空勾选，重新授权后不可直接删除', async () => {
  await renderPage(1, 11);
  await act(async () => checkbox('1').click());
  const key = ['current-user-permissions', leaveAccess.prefix];
  client.setQueryData(key, [leaveAccess.permissions.detail, leaveAccess.permissions.delete]);
  await renderPage(1, 11);
  expect(container.textContent).toContain('没有查看单据列表的权限');
  expect(container.textContent).not.toContain('LV-1');
  client.setQueryData(key, ['*']);
  await renderPage(1, 11);
  expect(checkbox('1').checked).toBe(false);
});
it('请假申请超出导出上限时提示范围，选择少量单据后允许导出', async () => {
  mocks.total = EXPORT_LIMIT + 1;
  await renderPage(1, 11);
  expect(container.textContent).toContain(
    `单次最多导出 ${EXPORT_LIMIT} 条，当前筛选结果为 ${mocks.total} 条`,
  );
  expect(exportMenu().disabled).toBe(true);
  await act(async () => checkbox('1').click());
  expect(container.textContent).not.toContain('单次最多导出');
  expect(exportMenu().disabled).toBe(false);
});
it('有导出权时可以勾选其他组织的他人申请，但不能下推或删除', async () => {
  await renderPage(1, 11);
  await act(async () => checkbox('other').click());
  expect(checkbox('other').checked).toBe(true);
  const button = (label: string) =>
    [...container.querySelectorAll('button')].find(
      (element) => element.textContent?.replace(/\s/g, '') === label,
    )!;
  expect(exportMenu().disabled).toBe(false);
  expect(button('下推').disabled).toBe(true);
  expect(button('删除').disabled).toBe(true);
});

it('未装配工作流也能按原单查看上下游，退回单可选但不能删除', async () => {
  client.setQueryData(
    ['current-user-permissions', leaveAccess.prefix],
    [leaveAccess.permissions.list, leaveAccess.permissions.detail, leaveAccess.permissions.delete],
  );
  await renderPage(1, 11);
  expect(container.textContent).toContain('待扩展');
  expect(checkbox('other').disabled).toBe(true);
  await act(async () => checkbox('returned').click());
  const button = (label: string) =>
    [...container.querySelectorAll('button')].find(
      (element) => element.textContent?.replace(/\s/g, '') === label,
    )!;
  expect(button('下推').disabled).toBe(false);
  expect(button('上下游').disabled).toBe(false);
  expect(button('删除').disabled).toBe(true);
});
it('详情权失效后清空审批选择，不保留无法取消的已选项', async () => {
  mocks.installed = true;
  await renderPage(1, 11);
  await act(async () => checkbox('returned').click());
  expect(checkbox('returned').checked).toBe(true);
  client.setQueryData(
    ['current-user-permissions', leaveAccess.prefix],
    [leaveAccess.permissions.list, leaveAccess.permissions.delete],
  );
  await renderPage(1, 11);
  expect(checkbox('returned').disabled).toBe(true);
  expect(checkbox('returned').checked).toBe(false);
  await act(async () => checkbox('1').click());
  expect((await confirmDelete()).description).toContain('LV-1');
});
it('退回单只能查看历史，和暂存单混选不能删除其中任何记录', async () => {
  mocks.installed = true;
  await renderPage(1, 11);
  const button = (label: string) =>
    [...container.querySelectorAll('button')].find(
      (element) => element.textContent?.replace(/\s/g, '') === label,
    )!;
  await act(async () => checkbox('returned').click());
  expect(button('查看流程图').disabled).toBe(false);
  expect(button('删除').disabled).toBe(true);
  await act(async () => checkbox('1').click());
  expect(button('查看流程图').disabled).toBe(true);
  expect(button('删除').disabled).toBe(true);
  await act(async () => button('删除').click());
  expect(mocks.confirm).not.toHaveBeenCalled();
  await act(async () => checkbox('returned').click());
  expect(button('删除').disabled).toBe(false);
});
it('跨页删除按确认时版本逐单提交，部分失败后只保留失败项', async () => {
  const upstream = billPushKeys.relations({
    objectKey: 'demo.office.request',
    id: '3',
    expectedOrgId: '2',
  });
  client.setQueryData(upstream, []);
  await renderPage(1, 11);
  await act(async () => checkbox('1').click());
  await renderPage(2, 12);
  await act(async () => checkbox('2').click());
  const confirmation = await confirmDelete();
  expect(confirmation.description).toContain('LV-1');
  expect(confirmation.description).toContain('LV-2');
  await renderPage(2, 13);
  mocks.remove
    .mockResolvedValueOnce('1')
    .mockRejectedValueOnce(new ApiError({ source: 'API', apiCode: 200001, message: '单据已变化' }));
  await act(async () => confirmation.onConfirm());
  expect(client.getQueryState(upstream)?.isInvalidated).toBe(true);
  expect(mocks.remove.mock.calls).toEqual([
    ['1', 11],
    ['2', 12],
  ]);
  expect(mocks.feedback.error).toHaveBeenCalledWith(
    expect.stringContaining('删除成功 1 项，失败 1 项'),
  );
  await renderPage(1, 11);
  const retry = await confirmDelete();
  expect(retry.description).not.toContain('LV-1');
  await act(async () => retry.onConfirm());
  expect(mocks.remove).toHaveBeenLastCalledWith('2', 13);
});
