// @vitest-environment jsdom
import { ConfigProvider } from 'antd';
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { componentKeys } from '../../componentKeys';
import { leaveAccess } from '../leave/permissions';
import { getLeaveSummary } from './api';
import OfficeHome from './OfficeHome';

const tabs = vi.hoisted(() => ({ openAddNewTab: vi.fn() }));
vi.mock('@/domain/common/home/QuickLaunchCard', () => ({ default: () => <span>快速发起</span> }));
vi.mock('@/stores/workbench', () => ({ useWorkbenchStore: { getState: () => tabs } }));
vi.mock('./api', () => ({ getLeaveSummary: vi.fn() }));

let root: Root;
let client: QueryClient;
let container: HTMLDivElement;
const grant = (permissions: string[]) =>
  client.setQueryData(['current-user-permissions', leaveAccess.prefix], permissions);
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
  grant([]);
  vi.mocked(getLeaveSummary).mockResolvedValue({ saved: '21', submitted: 7 });
});
afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

it('按激活状态和列表权限查询请假申请，暂存单删除使摘要失效，失权后仅保留快速发起', async () => {
  grant([leaveAccess.permissions.list]);
  await render(false);
  expect(getLeaveSummary).not.toHaveBeenCalled();
  await render();
  expect(getLeaveSummary).toHaveBeenCalledOnce();
  expect(container.textContent).toContain('21');
  expect(container.textContent).toContain('7');
  expect(button('新建请假申请')).toBeUndefined();
  await act(async () => {
    await client.invalidateQueries({ queryKey: ['demo', 'leave', 'list'] });
  });
  expect(getLeaveSummary).toHaveBeenCalledTimes(2);
  grant(['*']);
  await render();
  button('新建请假申请')!.click();
  expect(tabs.openAddNewTab).toHaveBeenCalledExactlyOnceWith('office', componentKeys.leaveEdit);
  grant([]);
  await render();
  expect(container.textContent).toBe('快速发起');
});
