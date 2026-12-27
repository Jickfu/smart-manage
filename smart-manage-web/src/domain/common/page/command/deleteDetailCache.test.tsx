// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { expect, it, vi } from 'vitest';
import { QueryClient, QueryClientProvider, useQuery } from '@tanstack/react-query';
import { ApiError } from '@/api/ApiError';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useIndividualDeleteMutation } from './useIndividualDeleteMutation';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ success: vi.fn(), warning: vi.fn(), error: vi.fn() }),
}));

it('删除后保活的详情必须停止展示旧对象，其他单据及结果未知的详情分别处理', async () => {
  installJsdomBrowserStubs();
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  const container = document.createElement('div');
  const root = createRoot(container);
  const detailKey = (id: string) => ['test', 'detail', id];
  for (const id of ['deleted', 'missing', 'unknown', 'other', 'closed'])
    client.setQueryData(detailKey(id), id);
  const load = vi.fn(async (id: string) => {
    if (id === 'deleted' || id === 'missing')
      throw new ApiError({ source: 'API', apiCode: 100404, message: '已删除' });
    return '更新' + id;
  });
  let execute!: () => Promise<unknown>;
  function Command() {
    const mutation = useIndividualDeleteMutation(
      async (id: string) => {
        if (id === 'unknown') throw new ApiError({ source: 'NETWORK', message: '网络故障' });
        if (id === 'missing')
          throw new ApiError({ source: 'API', apiCode: 100404, message: '已不存在' });
      },
      vi.fn(),
      detailKey,
      async () => {},
    );
    execute = () => mutation.mutateAsync(['deleted', 'missing', 'unknown', 'closed']);
    return null;
  }
  function Detail({ id }: { id: string }) {
    const query = useQuery({ queryKey: detailKey(id), queryFn: () => load(id) });
    return <span>{getBlockingQueryError(query) ? '不可用' : query.data}</span>;
  }
  try {
    await act(async () =>
      root.render(
        <QueryClientProvider client={client}>
          <Command />
          {['deleted', 'missing', 'unknown', 'other'].map((id) => (
            <Detail key={id} id={id} />
          ))}
        </QueryClientProvider>,
      ),
    );
    expect(container.textContent).toBe('deletedmissingunknownother');
    await act(async () => {
      await execute();
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
    expect(client.getQueryData(detailKey('closed'))).toBeUndefined();
    expect(container.textContent).toBe('不可用不可用更新unknownother');
    expect(load).not.toHaveBeenCalledWith('other');
  } finally {
    await act(async () => root.unmount());
    client.clear();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  }
});
