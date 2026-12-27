// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { expect, it, vi } from 'vitest';
import ListPage from '@/domain/common/page/list/ListPage';
import { useUserStore } from '@/stores/user';
import { jobApi } from './api';
import JobListPage from './JobListPage';
import { jobAccess } from './permissions';
import { jobQueryKeys } from './queryKeys';

vi.mock('./api', () => ({
  jobApi: { catalog: vi.fn(async () => []), listPage: vi.fn(), pause: vi.fn(), resume: vi.fn() },
}));
vi.mock('@/domain/common/page/list/ListPage', () => ({ default: vi.fn(() => null) }));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ success: vi.fn() }),
}));
const source = vi.hoisted(() => ({
  page: 1,
  records: Array.from({ length: 101 }, (_, index) => ({
    id: String(index + 1),
    version: index + 10,
    status: 'ENABLED',
  })),
}));
vi.mock('@/domain/common/page/list/useListPageQuery', () => ({
  useListPageQuery: () => ({
    records: source.page === 1 ? source.records.slice(0, 100) : source.records.slice(100),
    selectionScope: { key: 'all', total: 101, updatedAt: source.page, blocked: false },
    query: { isLoading: false },
  }),
}));

it.each(['pause', 'resume'] as const)(
  '跨页 %s 超过 100 项保留选择并阻断，取消一项后按原版本整批提交并使首页缓存失效',
  async (command) => {
    vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
    const client = new QueryClient({ defaultOptions: { queries: { staleTime: Infinity } } });
    client.setQueryData(['current-user-permissions', jobAccess.prefix], ['*']);
    useUserStore.getState().setUserInfo({
      id: '1',
      username: 'administrator',
      administrator: true,
      name: '测试管理员',
      avatar: '',
      assignments: [],
      themeColor: '',
    });
    const root = createRoot(document.createElement('div'));
    const list = () => vi.mocked(ListPage).mock.lastCall![0];
    const action = () => {
      const item = list().toolbarActions!.find((entry) => entry.key === command);
      if (!item?.key) throw new Error('缺少任务状态命令');
      return item;
    };
    const render = async (page: number) => {
      source.page = page;
      await act(async () =>
        root.render(
          <QueryClientProvider client={client}>
            <JobListPage
              appNumber="scheduler"
              tabKey="jobs"
              componentKey="jobs"
              title="定时任务"
              active
            />
          </QueryClientProvider>,
        ),
      );
    };
    for (const record of source.records) record.status = command === 'pause' ? 'ENABLED' : 'PAUSED';
    const keys = source.records.map((record) => record.id);
    try {
      await render(1);
      await act(async () => list().onSelectChange!(keys.slice(0, 100)));
      expect(action().disabled).toBe(false);
      await render(2);
      await act(async () => list().onSelectChange!(keys));
      expect(action().disabled).toBe(true);
      expect(list().selectedRowKeys).toEqual(keys);
      expect(list().tableNotice?.title).toBe('暂停或恢复任务单次最多选择 100 项，当前已选 101 项');
      expect(jobApi[command]).not.toHaveBeenCalled();
      await act(async () => list().onSelectChange!(keys.slice(0, 100)));
      expect(list().tableNotice).toBeUndefined();
      expect(action().disabled).toBe(false);
      const queryKey = jobQueryKeys.summary();
      client.setQueryData(queryKey, { pausedJobs: command === 'pause' ? 0 : 100 });
      await act(async () => action().onClick());
      expect(jobApi[command]).toHaveBeenCalledExactlyOnceWith(
        source.records.slice(0, 100).map(({ id, version }) => ({ id, version })),
      );
      expect(client.getQueryState(queryKey)?.isInvalidated).toBe(true);
    } finally {
      await act(async () => root.unmount());
      useUserStore.getState().clearUser();
      client.clear();
      vi.unstubAllGlobals();
    }
  },
);
