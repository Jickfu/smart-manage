// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { expect, it, vi } from 'vitest';
import { orgApi } from '../api';
import { orgQueryKeys } from '../queryKeys';
import { useAvailableOrgRefSelector } from './useAvailableOrgRefSelector';

it('业务选择器按需查询有效组织，回显历史值且不要求上级可用', async () => {
  const client = new QueryClient();
  const root = createRoot(document.createElement('div'));
  const department = {
    id: '2',
    number: 'RD2',
    name: '研发部',
    namePath: '已停用公司/研发部',
    parentId: '1',
  };
  const options = vi.spyOn(orgApi, 'options').mockResolvedValue([department]);
  const parents = vi.spyOn(orgApi, 'parentListPage');
  let selector!: ReturnType<typeof useAvailableOrgRefSelector>;
  function Fixture() {
    selector = useAvailableOrgRefSelector('选择固定组织');
    return null;
  }
  try {
    await act(async () =>
      root.render(
        <QueryClientProvider client={client}>
          <Fixture />
        </QueryClientProvider>,
      ),
    );
    expect(options).not.toHaveBeenCalled();
    expect(selector.displayRender({ id: '1', name: '已停用公司' })).toBe('已停用公司');
    const page = { pageNum: 1, pageSize: 10 };
    expect(await selector.fetchFn({ ...page, keyword: 'rd2' })).toEqual({
      records: [department],
      total: 1,
    });
    expect((await selector.fetchFn({ ...page, keyword: '已停用公司' })).total).toBe(1);
    expect(options).toHaveBeenCalledTimes(1);
    await client.invalidateQueries({ queryKey: orgQueryKeys.all });
    options.mockResolvedValueOnce([]);
    expect((await selector.fetchFn(page)).total).toBe(0);
    expect(parents).not.toHaveBeenCalled();
  } finally {
    await act(async () => root.unmount());
    client.clear();
    vi.restoreAllMocks();
  }
});
