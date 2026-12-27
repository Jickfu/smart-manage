// @vitest-environment jsdom
import { act, type ReactElement } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { OperationType } from '@/domain/common/page/types';
import { registerPageRegistrationModules } from '@/domain/common/registry/componentRegistry';
import { useWorkbenchStore } from '@/stores/workbench';
import { loginLogAccess } from './monitor/loginLog/permissions';
import { operateLogAccess } from './monitor/operateLog/permissions';
import LoginLogPage from './monitor/loginLog/LoginLogPage';
import LoginLogDetailPage from './monitor/loginLog/LoginLogDetailPage';
import loginPages from './monitor/loginLog/pageRegistration';
import OperateLogPage from './monitor/operateLog/OperateLogPage';
import OperateLogDetailPage from './monitor/operateLog/OperateLogDetailPage';
import operatePages from './monitor/operateLog/pageRegistration';
import SqlLogPage from './monitor/sql/SqlLogPage';
import SqlLogDetailPage from './monitor/sql/SqlLogDetailPage';
import sqlPages from './monitor/sql/pageRegistration';
import ScriptLogPage from './monitor/script/ScriptLogPage';
import ScriptLogDetailPage from './monitor/script/ScriptLogDetailPage';
import scriptPages from './monitor/script/pageRegistration';
import ExecutionListPage from './scheduler/execution/ExecutionListPage';
import ExecutionDetailPage from './scheduler/execution/ExecutionDetailPage';
import { executionAccess } from './scheduler/execution/permissions';
import executionPages from './scheduler/execution/pageRegistration';

registerPageRegistrationModules([loginPages, operatePages, sqlPages, scriptPages, executionPages]);
const record = {
  id: '1987654321098765432',
  createTime: '2027-01-01 00:00:00',
  startTime: '2026-12-31 23:59:59',
};

const post = vi.hoisted(() => vi.fn());
vi.mock('@/api/request', () => ({ default: { post } }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({}),
}));
vi.mock('@/domain/common/page/edit/EditPage', () => ({ default: () => null }));
// 只替换布局，保留首列链接、页签上下文、详情查询和接口请求体的真实路径。
vi.mock('@/domain/common/page/list/ListPage', () => ({
  default: ({
    columns,
  }: {
    columns: { render: (id: string, row: typeof record) => ReactElement }[];
  }) => columns[0]!.render(record.id, record),
}));

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  post.mockReset();
});

it.each([
  { List: LoginLogPage, Detail: LoginLogDetailPage, url: '/sys/log/login/detail' },
  { List: OperateLogPage, Detail: OperateLogDetailPage, url: '/sys/log/operate/detail' },
  { List: SqlLogPage, Detail: SqlLogDetailPage, url: '/sys/monitor/sql/log/detail' },
  { List: ScriptLogPage, Detail: ScriptLogDetailPage, url: '/sys/monitor/script/log/detail' },
  { List: ExecutionListPage, Detail: ExecutionDetailPage, url: '/sys/scheduler/execution/detail' },
])('$url 从列表打开详情时同时传递长 ID 和分区时间', async ({ List, Detail, url }) => {
  installJsdomBrowserStubs();
  const field = List === ExecutionListPage ? 'startTime' : 'createTime';
  const context = { [field]: record[field] };
  const openTab = vi.spyOn(useWorkbenchStore.getState(), 'addContentTab').mockReturnValue('opened');
  post.mockResolvedValue({ data: { data: { records: [], total: 0 } } });
  const container = document.createElement('div');
  const root = createRoot(container);
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  for (const access of [loginLogAccess, operateLogAccess, executionAccess]) {
    client.setQueryData(['current-user-permissions', access.prefix], [access.permissions.detail]);
  }
  const props = {
    appNumber: 'sys',
    componentKey: 'test',
    tabKey: 'test',
    title: '日志',
    active: true,
  };
  const render = (page: ReactElement) =>
    act(async () => root.render(<QueryClientProvider client={client}>{page}</QueryClientProvider>));
  try {
    await render(<List {...props} />);
    await act(async () => container.querySelector('button')!.click());
    const tab = openTab.mock.lastCall![1];
    expect(tab).toMatchObject({ billId: record.id, operationType: OperationType.VIEW, context });
    post.mockClear();
    await render(<Detail {...props} billId={tab.billId} />);
    expect(post).not.toHaveBeenCalled();
    await render(<Detail {...props} billId={tab.billId} context={tab.context} />);
    expect(post).toHaveBeenCalledWith(url, { id: record.id, ...context });
    expect(
      client
        .getQueryCache()
        .getAll()
        .some(
          (query) => query.queryKey.includes(record.id) && query.queryKey.includes(record[field]),
        ),
    ).toBe(true);
  } finally {
    await act(async () => root.unmount());
    client.clear();
  }
});
