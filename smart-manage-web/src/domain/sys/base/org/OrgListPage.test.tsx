// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import OrgListPage from './OrgListPage';
import { orgApi } from './api';
import { orgAccess } from './permissions';

vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));
vi.mock('./OrgEditModal', () => ({ default: () => null }));

it('按已封存筛选时包含历史组织，隐藏封存时清除冲突条件', async () => {
  installJsdomBrowserStubs();
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  client.setQueryData(['current-user-permissions', orgAccess.prefix], ['*']);
  vi.spyOn(orgApi, 'tree').mockResolvedValue([
    {
      id: 'A',
      name: '集团',
      number: 'A',
      orgType: 'GROUP',
      enabled: true,
      archived: false,
      children: [],
    },
  ]);
  vi.spyOn(orgApi, 'listPage').mockResolvedValue({
    records: [],
    total: 0,
    pageNum: 1,
    pageSize: 20,
  });
  const container = document.createElement('div');
  document.body.append(container);
  const root = createRoot(container);
  try {
    await act(async () =>
      root.render(
        <QueryClientProvider client={client}>
          <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
            <OrgListPage
              appNumber="base"
              componentKey="sys/base/org"
              tabKey="org"
              title="组织管理"
              active
            />
          </ConfigProvider>
        </QueryClientProvider>,
      ),
    );
    await vi.waitFor(() =>
      expect(orgApi.listPage).toHaveBeenCalledWith(
        expect.objectContaining({ parentId: 'A', showArchived: false }),
      ),
    );
    const header = [...container.querySelectorAll('.ant-table-header th')].find(
      (item) => item.textContent === '封存状态',
    )!;
    await act(async () => header.querySelector<HTMLElement>('.ant-table-filter-trigger')!.click());
    const popup = document.querySelector('.sm-list-column-filter')!;
    const archived = [...popup.querySelectorAll('label')].find(
      (item) => item.textContent === '已封存',
    )!;
    await act(async () => archived.querySelector<HTMLInputElement>('input')!.click());
    await act(async () =>
      [...popup.querySelectorAll('button')]
        .find((item) => item.textContent?.replace(/\s/g, '') === '确定')!
        .click(),
    );
    await vi.waitFor(() =>
      expect(orgApi.listPage).toHaveBeenLastCalledWith(
        expect.objectContaining({
          showArchived: true,
          filters: JSON.stringify([
            { field: 'archived', type: 'boolean', operator: 'IN', values: [true] },
          ]),
        }),
      ),
    );
    const toggle = [...container.querySelectorAll('label')]
      .find((item) => item.textContent === '显示封存')!
      .querySelector('input')!;
    expect(toggle.checked).toBe(true);
    await act(async () => toggle.click());
    expect(orgApi.listPage).toHaveBeenLastCalledWith(
      expect.objectContaining({ showArchived: false, filters: undefined }),
    );
  } finally {
    await act(async () => root.unmount());
    client.clear();
    container.remove();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  }
});
