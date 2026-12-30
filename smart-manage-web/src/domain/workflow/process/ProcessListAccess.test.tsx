// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { beforeEach, afterEach, expect, it, vi } from 'vitest';
import ListPage from '@/domain/common/page/list/ListPage';
import DesignListPage from './design/DesignListPage';
import ManagementListPage from './management/ManagementListPage';
import InstanceListPage from './runtime/InstanceListPage';
import HistoryListPage from './runtime/HistoryListPage';
import LogListPage from './runtime/LogListPage';
import TaskMonitorPage from './runtime/TaskMonitorPage';
import NoticeList from './runtime/notice/NoticeList';
import { managementAccess } from './management/permissions';
import { designAccess } from './design/permissions';
import { instanceAccess } from './runtime/permissions';
import { historyAccess } from './runtime/history/permissions';
import { logAccess } from './runtime/log/permissions';
import { monitorAccess } from './runtime/monitor/permissions';
import { noticeAccess } from './runtime/notice/permissions';

const state = vi.hoisted(() => ({
  administrator: false,
  get: vi.fn(),
  post: vi.fn(),
  confirm: vi.fn(),
}));
vi.mock('@/api/request', () => ({ default: state }));
vi.mock('@/stores/user', () => ({
  selectIsAdministrator: () => state.administrator,
  useUserStore: () => state.administrator,
}));
vi.mock('@/stores/workbench', () => ({ useWorkbenchStore: () => vi.fn() }));
vi.mock('@/domain/common/page/list/ListPage', () => ({ default: vi.fn(() => null) }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ success: vi.fn(), warning: vi.fn() }),
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => state.confirm,
}));
vi.mock('./runtime/ManagementDialog', () => ({ default: () => null }));
vi.mock('./management/MatchSimulation', () => ({ MatchSimulation: () => null }));
vi.mock('./management/BindingHistory', () => ({ BindingHistory: () => null }));

let root: Root;
let client: QueryClient;
const props = {
  active: true,
  componentKey: 'list',
  appNumber: 'process',
  tabKey: 'list',
  title: '列表',
};
const current = () => vi.mocked(ListPage).mock.lastCall![0];
const permissionKey = (prefix: string) => ['current-user-permissions', prefix];
const row = { id: '99', version: 2, name: '测试方案', enabled: false };
const pages = [
  { Page: DesignListPage, prefix: designAccess.prefix },
  { Page: ManagementListPage, prefix: managementAccess.prefix },
  { Page: InstanceListPage, prefix: instanceAccess.prefix },
  { Page: HistoryListPage, prefix: historyAccess.prefix },
  { Page: LogListPage, prefix: logAccess.prefix },
  { Page: TaskMonitorPage, prefix: monitorAccess.prefix },
  { Page: NoticeList, prefix: noticeAccess.prefix },
];
beforeEach(() => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  root = createRoot(document.createElement('div'));
  state.administrator = false;
  state.get.mockResolvedValue({ data: { data: [] } });
  state.post.mockResolvedValue({ data: { data: { total: 1, records: [row] } } });
  for (const { prefix } of pages) client.setQueryData(permissionKey(prefix), ['*']);
});
afterEach(() => {
  act(() => root.unmount());
  client.clear();
  vi.clearAllMocks();
  vi.unstubAllGlobals();
});
async function render(Page: typeof ManagementListPage, context?: Record<string, string>) {
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <Page {...props} context={context} />
      </QueryClientProvider>,
    ),
  );
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
}
it('工作台定位适用流程时，关键词与当前流程一起查询，重新定位清空原查询', async () => {
  await render(ManagementListPage, { revision: '1', definitionId: '100' });
  act(() => current().onQuickSearch?.('差旅'));
  expect(state.post.mock.lastCall?.[1]).toMatchObject({ definitionId: '100', keyword: '差旅' });
  expect(current().quickSearchKeyword).toBe('差旅');
  await render(ManagementListPage, { revision: '2', definitionId: '101' });
  expect(state.post.mock.lastCall?.[1]).toMatchObject({ definitionId: '101', keyword: undefined });
  expect(current().quickSearchKeyword).toBe('');
});
it.each(pages)('$prefix 只按自身列表授权查询，收权后不显示缓存', async ({ Page, prefix }) => {
  client.setQueryData(permissionKey(prefix), []);
  await render(Page);
  expect(state.post).not.toHaveBeenCalled();
  expect(state.get).not.toHaveBeenCalled();
  expect(current().error?.message).toContain('没有查看此列表的权限');
  client.setQueryData(permissionKey(prefix), ['*']);
  await render(Page);
  expect(current().dataSource).toEqual([row]);
  client.setQueryData(permissionKey(prefix), []);
  await render(Page);
  expect(current().dataSource).toEqual([]);
  expect(current().total).toBe(0);
});
it.each([
  { administrator: false, automationAuthorized: null, enabled: false, allowed: true },
  { administrator: false, automationAuthorized: true, enabled: false, allowed: false },
  { administrator: false, automationAuthorized: true, enabled: true, allowed: false },
  { administrator: true, automationAuthorized: false, enabled: false, allowed: false },
  { administrator: true, automationAuthorized: false, enabled: true, allowed: true },
  { administrator: true, automationAuthorized: true, enabled: false, allowed: true },
])(
  '管理员 $administrator、授权 $automationAuthorized、已启用 $enabled 时切换方案状态允许 $allowed',
  async ({ administrator, automationAuthorized, enabled, allowed }) => {
    state.administrator = administrator;
    state.post.mockResolvedValue({
      data: { data: { records: [{ ...row, automationAuthorized, enabled }], total: 1 } },
    });
    await render(ManagementListPage);
    act(() => current().onSelectChange?.([row.id]));
    const action = current().toolbarActions!.find(
      (entry) => entry.key === (enabled ? 'deactivate' : 'activate'),
    );
    if (!action?.key) throw new Error('缺少方案启停命令');
    expect(action.disabled).toBe(!allowed);
    act(() => {
      action.onClick();
    });
    expect(state.confirm).toHaveBeenCalledTimes(allowed ? 1 : 0);
  },
);
