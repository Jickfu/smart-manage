import { onlineManager, QueryClient, QueryObserver } from '@tanstack/react-query';
import { describe, expect, it, vi } from 'vitest';
import {
  getEditSavePostCommitFeedback,
  refreshEditQueries,
  runEditSavePostCommit,
} from './editSavePostCommit';

describe('编辑保存后的本地同步', () => {
  it('先同步页签，再刷新缓存', async () => {
    const phases: string[] = [];
    const result = await runEditSavePostCommit({
      syncTab: () => {
        phases.push('tab');
      },
      refreshCache: async () => {
        phases.push('cache');
      },
    });
    expect(phases).toEqual(['tab', 'cache']);
    expect(result).toBe('success');
    expect(getEditSavePostCommitFeedback(result, true)).toEqual({
      type: 'success',
      message: '新增成功',
    });
  });

  it('页签失败后仍刷新缓存，并只报告页签失败', async () => {
    const refreshCache = vi.fn().mockResolvedValue(undefined);
    const result = await runEditSavePostCommit({
      syncTab: () => {
        throw new Error('registration missing');
      },
      refreshCache,
    });
    expect(refreshCache).toHaveBeenCalledOnce();
    expect(result).toBe('tab-sync-failed');
    expect(getEditSavePostCommitFeedback(result, true)).toEqual({
      type: 'error',
      message: '保存已成功，但工作台页签同步失败',
    });
  });

  it('缓存失败不否定已经完成的页签同步', async () => {
    const syncTab = vi.fn();
    const result = await runEditSavePostCommit({
      syncTab,
      refreshCache: vi.fn().mockRejectedValue(new Error('offline')),
    });
    expect(syncTab).toHaveBeenCalledOnce();
    expect(result).toBe('cache-refresh-failed');
    expect(getEditSavePostCommitFeedback(result, false)).toEqual({
      type: 'warning',
      message: '保存已成功，但页面数据刷新失败',
    });
  });

  it('刷新不复用写入前的首查，相同查询只启动一次且不打断静态新增数据', async () => {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const key = ['edit', 'list'];
    const defaultsKey = ['edit', 'create'];
    let finishInitial!: (records: string[]) => void;
    const initial = new Promise<string[]>((resolve) => {
      finishInitial = resolve;
    });
    const load = vi.fn().mockReturnValueOnce(initial).mockResolvedValue(['新增记录']);
    const loadDefaults = vi.fn().mockReturnValue(initial);
    const list = new QueryObserver(client, {
      queryKey: key,
      queryFn: load,
      meta: { listPage: true },
    });
    const creating = new QueryObserver(client, {
      queryKey: defaultsKey,
      queryFn: loadDefaults,
      staleTime: 'static',
    });
    const stopList = list.subscribe(() => {});
    const stopCreating = creating.subscribe(() => {});
    try {
      const refresh = refreshEditQueries(client, [['edit'], key]);
      await new Promise((resolve) => setTimeout(resolve, 0));
      finishInitial(['旧数据']);
      await refresh;
      expect(load).toHaveBeenCalledTimes(2);
      expect(client.getQueryData(key)).toEqual(['新增记录']);
      expect(loadDefaults).toHaveBeenCalledOnce();
      await vi.waitFor(() => expect(client.getQueryData(defaultsKey)).toEqual(['旧数据']));
    } finally {
      stopList();
      stopCreating();
      client.clear();
    }
  });

  it('保存成功后刷新因断网暂停，应提示未刷新且允许重连恢复', async () => {
    const client = new QueryClient({ defaultOptions: { queries: { staleTime: Infinity } } });
    const key = ['edit', 'detail'];
    client.setQueryData(key, { version: 1 });
    const query = new QueryObserver(client, {
      queryKey: key,
      queryFn: async () => ({ version: 2 }),
    });
    const stop = query.subscribe(() => {});
    client.mount();
    onlineManager.setOnline(false);
    try {
      const outcome = await runEditSavePostCommit({
        syncTab: () => {},
        refreshCache: () => refreshEditQueries(client, [key]),
      });
      expect(client.getQueryState(key)?.fetchStatus).toBe('paused');
      expect(outcome).toBe('cache-refresh-failed');
      onlineManager.setOnline(true);
      await vi.waitFor(() => expect(client.getQueryData(key)).toEqual({ version: 2 }));
    } finally {
      onlineManager.setOnline(true);
      stop();
      client.unmount();
      client.clear();
    }
  });

  it('同一前缀下列表先失败，仍等待详情回显并保留刷新警告', async () => {
    const client = new QueryClient({
      defaultOptions: { queries: { retry: false, staleTime: Infinity } },
    });
    const listKey = ['edit', 'list'];
    const detailKey = ['edit', 'detail', '1'];
    const otherKey = ['edit', 'detail', '2'];
    client.setQueryData(listKey, []);
    client.setQueryData(detailKey, { version: 1 });
    client.setQueryData(otherKey, { version: 1 });
    let resolveDetail!: (value: { version: number }) => void;
    const list = new QueryObserver(client, {
      queryKey: listKey,
      queryFn: async () => {
        throw new Error('列表刷新失败');
      },
    });
    const detail = new QueryObserver(client, {
      queryKey: detailKey,
      queryFn: () =>
        new Promise<{ version: number }>((resolve) => {
          resolveDetail = resolve;
        }),
    });
    const stopList = list.subscribe(() => {});
    const stopDetail = detail.subscribe(() => {});
    const complete = vi.fn();
    const saved = runEditSavePostCommit({
      syncTab: () => {},
      refreshCache: () => refreshEditQueries(client, [['edit']]),
    }).then(complete);
    await new Promise((resolve) => setTimeout(resolve, 0));
    expect(client.getQueryState(listKey)?.status).toBe('error');
    expect(complete).not.toHaveBeenCalled();
    resolveDetail({ version: 2 });
    await saved;
    expect(client.getQueryData(detailKey)).toEqual({ version: 2 });
    expect(client.getQueryState(otherKey)?.isInvalidated).toBe(true);
    expect(complete).toHaveBeenCalledExactlyOnceWith('cache-refresh-failed');
    stopDetail();
    stopList();
    client.clear();
  });

  it('两个阶段均失败时保留完整结果', async () => {
    const result = await runEditSavePostCommit({
      syncTab: vi.fn().mockRejectedValue(new Error('tab')),
      refreshCache: vi.fn().mockRejectedValue(new Error('cache')),
    });
    expect(result).toBe('tab-sync-and-cache-refresh-failed');
    expect(getEditSavePostCommitFeedback(result, false)).toEqual({
      type: 'error',
      message: '保存已成功，但页签同步和页面数据刷新均失败',
    });
    expect(getEditSavePostCommitFeedback('success', false).message).toBe('保存成功');
  });
});
