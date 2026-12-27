// @vitest-environment jsdom
import { ConfigProvider } from 'antd';
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import { getExportLimitNotice } from '@/domain/common/dataExchange/exportLimit';
import { OperationType } from '@/domain/common/page/types';
import { componentKeys } from '@/domain/demo/componentKeys';
import { useWorkbenchStore } from '@/stores/workbench';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { purchaseRequisitionAccess } from './permissions';
import { purchaseRequisitionQueryKeys } from './queryKeys';
import PurchaseRequisitionListPage from './PurchaseRequisitionListPage';

const mocks = vi.hoisted(() => ({
  confirm: vi.fn(),
  remove: vi.fn(),
  export: vi.fn(),
  feedback: { success: vi.fn(), error: vi.fn(), warning: vi.fn() },
  page: 1,
  total: 2,
  version: 11,
  updatedAt: 0,
}));
vi.mock('./api', () => ({ purchaseRequisitionApi: { delete: mocks.remove } }));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => mocks.confirm,
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => mocks.feedback,
}));
vi.mock('@/domain/common/dataExchange/useArtifactExport', () => ({
  useArtifactExport: () => ({ mutate: mocks.export }),
}));
vi.mock('@/domain/common/page/list/useListPageQuery', () => ({
  useListPageQuery: () => ({
    selectionScope: { key: 'all', total: mocks.total, updatedAt: mocks.updatedAt, blocked: false },
    records: [
      {
        id: String(mocks.page),
        number: `PR-${mocks.page}`,
        version: mocks.version,
        billStatus: 'A',
      },
    ],
    pageNum: mocks.page,
    total: mocks.total,
    pageSize: 1,
    columnFilters: [],
    query: { isLoading: false },
  }),
}));

let client: QueryClient;
let container: HTMLDivElement;
let root: ReturnType<typeof createRoot>;

async function renderPage(page: number, version = page + 10) {
  mocks.page = page;
  mocks.version = version;
  mocks.updatedAt += 1;
  await act(async () =>
    root.render(
      <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
        <QueryClientProvider client={client}>
          <PurchaseRequisitionListPage
            appNumber="demo"
            tabKey="test"
            componentKey="list"
            title="采购申请"
            active
          />
        </QueryClientProvider>
      </ConfigProvider>,
    ),
  );
}

async function command(label: string) {
  const button = [...container.querySelectorAll('button')].find(
    (item) => item.textContent?.replace(/\s/g, '') === label,
  );
  expect(button).toBeTruthy();
  await act(async () => button!.click());
}

beforeEach(() => {
  vi.clearAllMocks();
  mocks.total = 2;
  installJsdomBrowserStubs();
  client = new QueryClient({ defaultOptions: { queries: { staleTime: Infinity } } });
  client.setQueryData(['current-user-permissions', purchaseRequisitionAccess.prefix], ['*']);
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
});

afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  container.remove();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

it('跨页勾选以选中数为准，允许正好一万条', () => {
  expect(getExportLimitNotice(10000, 20000)).toBeUndefined();
  expect(getExportLimitNotice(10001, 20000)?.title).toContain('已选 10001 条');
});

it('筛选结果超限只禁用导出，勾选有效范围后可以导出所选记录', async () => {
  mocks.total = 10000;
  await renderPage(1);
  const exportButton = () =>
    [...container.querySelectorAll('button')].find(
      (button) => button.textContent?.replace(/\s/g, '') === '按导出模板导出',
    )!;
  expect(exportButton().disabled).toBe(false);
  mocks.total = 10001;
  await renderPage(1);
  expect(exportButton().disabled).toBe(true);
  expect(container.textContent).toContain('当前筛选结果为 10001 条');
  await act(async () =>
    container.querySelector<HTMLInputElement>('tr[data-row-key="1"] input')!.click(),
  );
  expect(exportButton().disabled).toBe(false);
  await command('按导出模板导出');
  expect(mocks.export).toHaveBeenCalledWith(expect.objectContaining({ ids: ['1'] }));
});

it('点击单号只打开详情，翻页勾选后导出和删除仅提交主动选择的记录', async () => {
  const openBillTab = vi
    .spyOn(useWorkbenchStore.getState(), 'openBillTab')
    .mockReturnValue('opened');
  await renderPage(1);
  await command('PR-1');
  expect(openBillTab).toHaveBeenCalledWith(
    'demo',
    componentKeys.purchaseRequisitionEdit,
    '1',
    OperationType.EDIT,
  );
  expect(container.textContent).not.toContain('已选');
  await renderPage(2);
  await act(async () =>
    container.querySelector<HTMLInputElement>('tr[data-row-key="2"] input')!.click(),
  );
  await command('按导出模板导出');
  expect(mocks.export).toHaveBeenCalledWith(expect.objectContaining({ ids: ['2'] }));
  await command('删除');
  const confirmation = mocks.confirm.mock.calls[0]![0];
  expect(confirmation.description).not.toContain('PR-1');
  expect(confirmation.description).toContain('PR-2');
  await act(async () => confirmation.onConfirm());
  expect(mocks.remove.mock.calls).toEqual([[{ id: '2', version: 12 }]]);
});

it('跨页确认后新响应不改写本次提交，重试只提交失败项的最新版本', async () => {
  await renderPage(1);
  await act(async () =>
    container.querySelector<HTMLElement>('tr[data-row-key="1"] td:last-child')!.click(),
  );
  await renderPage(2);
  await act(async () =>
    container.querySelector<HTMLInputElement>('tr[data-row-key="2"] input')!.click(),
  );
  const invalidate = vi.spyOn(client, 'invalidateQueries');
  expect(container.textContent).toContain('已选 2 条');
  await command('按导出模板导出');
  expect(mocks.export).toHaveBeenCalledWith(expect.objectContaining({ ids: ['1', '2'] }));
  await command('删除');
  const confirmation = mocks.confirm.mock.calls[0]![0];
  expect(confirmation.description).toContain('PR-1');
  expect(confirmation.description).toContain('PR-2');
  await renderPage(2, 13);
  mocks.remove
    .mockResolvedValueOnce('1')
    .mockRejectedValueOnce(new ApiError({ source: 'API', apiCode: 200001, message: '不允许删除' }));
  await act(async () => confirmation.onConfirm());
  expect(mocks.remove.mock.calls.flat()).toEqual([
    { id: '1', version: 11 },
    { id: '2', version: 12 },
  ]);
  expect(invalidate).toHaveBeenCalledWith(
    { queryKey: purchaseRequisitionQueryKeys.lists() },
    { throwOnError: true },
  );
  expect(mocks.feedback.error).toHaveBeenCalledWith(
    expect.stringContaining('删除成功 1 项，失败 1 项'),
  );
  await command('按导出模板导出');
  expect(mocks.export).toHaveBeenLastCalledWith(expect.objectContaining({ ids: ['2'] }));
  await renderPage(1);
  await command('删除');
  await act(async () => mocks.confirm.mock.calls[1]![0].onConfirm());
  expect(mocks.remove).toHaveBeenCalledTimes(3);
  expect(mocks.remove).toHaveBeenLastCalledWith({ id: '2', version: 13 });
  expect(container.textContent).not.toContain('已选');
});

it('只有列表权限时单号显示为普通文本', async () => {
  client.setQueryData(
    ['current-user-permissions', purchaseRequisitionAccess.prefix],
    [purchaseRequisitionAccess.permissions.list],
  );
  await renderPage(1);
  expect(container.textContent).toContain('PR-1');
  expect(
    [...container.querySelectorAll('button')].some((item) => item.textContent === 'PR-1'),
  ).toBe(false);
});
