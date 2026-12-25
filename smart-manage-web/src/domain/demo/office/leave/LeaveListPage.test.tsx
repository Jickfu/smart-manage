// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { leaveAccess } from './permissions';
import LeaveListPage from './LeaveListPage';

const mocks = vi.hoisted(() => ({
  confirm: vi.fn(),
  remove: vi.fn(),
  feedback: { success: vi.fn(), error: vi.fn(), warning: vi.fn() },
  page: 1,
  version: 1,
  updatedAt: 0,
}));
vi.mock('./api', () => ({ leaveApi: { delete: mocks.remove } }));
vi.mock('@/stores/user', () => ({
  useUserStore: (select: (state: { userInfo: { id: string } }) => unknown) =>
    select({ userInfo: { id: '7' } }),
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => mocks.confirm,
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => mocks.feedback,
}));
vi.mock('@/domain/common/page/list/useListPageQuery', () => ({
  useListPageQuery: () => ({
    selectionScope: { key: 'all', total: 6, updatedAt: mocks.updatedAt, blocked: false },
    records: [
      {
        id: String(mocks.page),
        number: `LV-${mocks.page}`,
        version: mocks.version,
        billStatus: 'A',
        applicantId: '7',
      },
      { id: 'other', number: 'LV-OTHER', billStatus: 'A', applicantId: '8' },
      {
        id: 'returned',
        number: 'LV-RETURNED',
        billStatus: 'A',
        applicantId: '7',
        currentInstanceId: '100',
      },
    ],
    pageNum: mocks.page,
    total: 6,
    pageSize: 3,
    query: { isEnabled: true, isPending: false },
  }),
}));

let client: QueryClient;
let container: HTMLDivElement;
let root: ReturnType<typeof createRoot>;
beforeEach(() => {
  vi.clearAllMocks();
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
async function confirmDelete() {
  const remove = [...container.querySelectorAll('button')].find(
    (button) => button.textContent?.replace(/\s/g, '') === '删除',
  );
  await act(async () => remove!.click());
  return mocks.confirm.mock.lastCall![0];
}
it('他人及退回的暂存单不可选，没有详情权时只展示单号', async () => {
  client.setQueryData(
    ['current-user-permissions', leaveAccess.prefix],
    [leaveAccess.permissions.delete],
  );
  await renderPage(1, 11);
  expect(checkbox('other').disabled).toBe(true);
  expect(checkbox('returned').disabled).toBe(true);
  expect(checkbox('1').disabled).toBe(false);
  expect(container.querySelector('tr[data-row-key="1"] button')).toBeNull();
});
it('跨页删除按确认时版本逐单提交，部分失败后只保留失败项', async () => {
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
