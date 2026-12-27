// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { expect, it, vi } from 'vitest';
import ListPage from '@/domain/common/page/list/ListPage';
import JobListPage from './scheduler/job/JobListPage';
import EmailAccountListPage from './message/email/EmailAccountListPage';

const mocks = vi.hoisted(() => ({
  confirm: vi.fn(),
  deleteJob: vi.fn(),
  deleteAccount: vi.fn(),
  version: 1,
}));
vi.mock('./scheduler/job/api', () => ({
  jobApi: { catalog: async () => [], delete: mocks.deleteJob },
}));
vi.mock('./message/email/api', () => ({
  emailApi: { accountList: vi.fn(), accountDelete: mocks.deleteAccount },
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => mocks.confirm,
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ success: vi.fn() }),
}));
vi.mock('@/domain/common/page/list/ListPage', () => ({ default: vi.fn(() => null) }));
vi.mock('@/api/user', () => ({ getCurrentPermissions: async () => ['*'] }));
vi.mock('@/domain/common/page/list/useListPageQuery', () => ({
  useListPageQuery: () => ({
    records: [
      { id: '1', name: '账号', jobName: '任务', appName: '应用', version: mocks.version },
      { id: '2', version: 1 },
    ],
    selectionScope: { key: 'all', total: 2, updatedAt: mocks.version, blocked: false },
    query: { isLoading: false },
  }),
}));

it.each(['任务', '账号'])('删除%s时确认后始终提交弹框中的原始对象及版本', async (label) => {
  vi.clearAllMocks();
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  const client = new QueryClient();
  const root = createRoot(document.createElement('div'));
  const Page = label === '任务' ? JobListPage : EmailAccountListPage;
  const list = () => vi.mocked(ListPage).mock.lastCall![0];
  const render = (version: number) => {
    mocks.version = version;
    return act(async () =>
      root.render(
        <QueryClientProvider client={client}>
          <Page appNumber="app" componentKey="list" tabKey="list" active title="列表" />
        </QueryClientProvider>,
      ),
    );
  };
  try {
    await render(1);
    await act(async () => list().onSelectChange!(['1']));
    const command = list().toolbarActions!.find((action) => action.key === 'delete');
    if (!command?.key) throw new Error('缺少删除命令');
    await act(async () => command.onClick());
    const confirmation = mocks.confirm.mock.lastCall![0];
    expect(confirmation.description).toContain(label);
    await render(2);
    await act(async () => list().onSelectChange!(['2']));
    await act(async () => confirmation.onConfirm());
    if (label === '任务') expect(mocks.deleteJob).toHaveBeenCalledExactlyOnceWith('1', 1);
    else expect(mocks.deleteAccount).toHaveBeenCalledExactlyOnceWith({ id: '1', version: 1 });
  } finally {
    await act(async () => root.unmount());
    client.clear();
    vi.unstubAllGlobals();
  }
});
