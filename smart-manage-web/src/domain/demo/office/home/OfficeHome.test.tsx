// @vitest-environment jsdom
import { ConfigProvider } from 'antd';
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { OperationType } from '@/domain/common/page/types';
import { componentKeys } from '../../componentKeys';
import { expenseAccess } from '../expense/permissions';
import { leaveAccess } from '../leave/permissions';
import { travelAccess } from '../travel/permissions';
import { travelApi } from '../travel/api';
import { getApplicationSummary } from './api';
import OfficeHome from './OfficeHome';

const tabs = vi.hoisted(() => ({ openAddNewTab: vi.fn(), openBillTab: vi.fn() }));
vi.mock('@/domain/common/home/QuickLaunchCard', () => ({ default: () => <span>快速发起</span> }));
vi.mock('@/stores/workbench', () => ({ useWorkbenchStore: { getState: () => tabs } }));
vi.mock('@/pages/workbench/useMenuNavigation', () => ({
  useMenuNavigation: () => () => undefined,
}));
vi.mock('./api', () => ({ getApplicationSummary: vi.fn() }));
vi.mock('../travel/api', () => ({ travelApi: { list: vi.fn() } }));

let root: Root;
let client: QueryClient;
let container: HTMLDivElement;
const grant = (prefix: string, permissions: string[]) =>
  client.setQueryData(['current-user-permissions', prefix], permissions);
const button = (name: string) =>
  [...container.querySelectorAll('button')].find((item) => item.textContent === name);
async function render(active = true) {
  await act(async () =>
    root.render(
      <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
        <QueryClientProvider client={client}>
          <OfficeHome active={active} />
        </QueryClientProvider>
      </ConfigProvider>,
    ),
  );
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
}
beforeEach(() => {
  installJsdomBrowserStubs();
  vi.clearAllMocks();
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  container = document.createElement('div');
  root = createRoot(container);
  for (const resource of [leaveAccess, travelAccess, expenseAccess]) grant(resource.prefix, []);
  vi.mocked(getApplicationSummary).mockResolvedValue({ saved: '21', submitted: 7 });
});
afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

it('按激活状态和各自列表权限查询申请，暂存单删除使摘要失效，失权后仅保留快速发起', async () => {
  grant(leaveAccess.prefix, [leaveAccess.permissions.list]);
  await render(false);
  expect(getApplicationSummary).not.toHaveBeenCalled();
  await render();
  expect(getApplicationSummary).toHaveBeenCalledExactlyOnceWith('leave');
  expect(travelApi.list).not.toHaveBeenCalled();
  expect(container.textContent).toContain('21');
  expect(container.textContent).not.toContain('出差申请');
  expect(button('新建请假申请')).toBeUndefined();
  await act(async () => {
    await client.invalidateQueries({ queryKey: ['demo', 'leave', 'list'] });
  });
  expect(getApplicationSummary).toHaveBeenCalledTimes(2);
  grant(leaveAccess.prefix, ['*']);
  grant(travelAccess.prefix, ['*']);
  await render();
  button('新建请假申请')!.click();
  button('新建出差申请')!.click();
  expect(tabs.openAddNewTab).toHaveBeenCalledWith('office', componentKeys.leaveEdit);
  expect(tabs.openAddNewTab).toHaveBeenCalledWith('office', componentKeys.travelEdit);
  grant(leaveAccess.prefix, []);
  grant(travelAccess.prefix, []);
  await render();
  expect(container.textContent).toBe('快速发起');
});

it('报销草稿不能新建，按详情和保存权限区分只读与费用补录', async () => {
  const { list, detail, save } = expenseAccess.permissions;
  grant(expenseAccess.prefix, [list]);
  client.setQueryData(['demo', 'expense', 'list', 'home-recent'], {
    records: [
      {
        id: '56',
        number: 'EX-56',
        sourceNumber: 'TR-55',
        billStatus: 'A',
        departure: '深圳',
        destination: '上海',
      },
    ],
  });
  await render();
  expect(container.textContent).toContain('TR-55');
  expect(container.textContent).not.toContain('新建');
  expect(button('补录费用')).toBeUndefined();
  expect(button('查看')).toBeUndefined();
  grant(expenseAccess.prefix, [list, detail]);
  await render();
  button('查看')!.click();
  expect(tabs.openBillTab).toHaveBeenCalledWith(
    'office',
    componentKeys.expenseEdit,
    '56',
    OperationType.VIEW,
  );
  grant(expenseAccess.prefix, [list, detail, save]);
  await render();
  button('补录费用')!.click();
  expect(tabs.openBillTab).toHaveBeenCalledWith(
    'office',
    componentKeys.expenseEdit,
    '56',
    OperationType.EDIT,
  );
  expect(container.textContent).not.toContain('新建');
  grant(expenseAccess.prefix, []);
  await render();
  expect(container.textContent).not.toContain('TR-55');
});
