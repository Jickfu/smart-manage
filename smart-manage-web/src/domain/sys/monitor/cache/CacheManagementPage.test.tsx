// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import ListPage from '@/domain/common/page/list/ListPage';
import { cacheApi } from './api';
import CacheManagementPage from './CacheManagementPage';
import CacheValuePage from './CacheValuePage';
import { cacheQueryKeys } from './queryKeys';
import type { CacheValue } from './types';

const mocks = vi.hoisted(() => ({
  can: vi.fn(() => true),
  confirm: vi.fn(),
  success: vi.fn(),
  warning: vi.fn(),
  fromError: vi.fn(),
  records: Array.from({ length: 101 }, (_, index) => ({
    identity: `REDIS|entries|entries:${index}`,
    cacheName: 'entries',
    cacheDisplayName: '条目',
    key: `entries:${index}`,
    storage: 'REDIS' as const,
    type: 'string',
    valueReadable: true,
    currentNodeOnly: false,
  })),
}));
vi.mock('./api', () => ({
  cacheApi: {
    scopeTree: vi.fn(async () => [
      {
        type: 'APPLICATION',
        name: '应用缓存',
        children: [
          {
            type: 'CACHE',
            name: '用户信息',
            resourceKey: 'entries',
            lookupType: 'USER_ID',
            children: [],
          },
          {
            type: 'CACHE',
            name: '基础数据选项',
            resourceKey: 'options',
            lookupType: 'CATEGORY_NUMBER',
            children: [],
          },
          {
            type: 'CACHE',
            name: '系统参数',
            resourceKey: 'params',
            lookupType: 'FIXED',
            children: [],
          },
        ],
      },
      {
        type: 'INFRASTRUCTURE',
        name: '基础设施缓存',
        children: [
          {
            type: 'INFRASTRUCTURE',
            name: '实例注册',
            resourceKey: 'nodes',
            lookupType: 'INDEX',
            children: [],
          },
          {
            type: 'INFRASTRUCTURE',
            name: '验证码',
            resourceKey: 'captchas',
            lookupType: 'CATEGORY_ONLY',
            children: [],
          },
        ],
      },
    ]),
    listPage: vi.fn(async () => ({
      records: mocks.records,
      pageSize: 20,
      pageNum: 1,
      total: mocks.records.length,
    })),
    delete: vi.fn(async () => '1'),
    clear: vi.fn(async () => '已清理'),
    clearAll: vi.fn(async () => '已清空'),
    value: vi.fn(async () => ({ items: [], type: 'string', truncated: false })),
  },
}));
vi.mock('@/domain/common/page/list/ListPage', () => ({ default: vi.fn(() => null) }));
vi.mock('@/domain/common/page/edit/EditPage', () => ({ default: () => null }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({
    success: mocks.success,
    warning: mocks.warning,
    fromError: mocks.fromError,
  }),
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => mocks.confirm,
}));
vi.mock('@/domain/common/page/access/usePermissionAccess', () => ({
  usePermissionAccess: () => ({ can: mocks.can }),
}));

let root: ReturnType<typeof createRoot>;
let client: QueryClient;
const list = () => vi.mocked(ListPage).mock.lastCall![0];
const action = (key: string) => {
  const item = list().toolbarActions!.find((entry) => entry.key === key);
  if (!item?.key) throw new Error(`缺少命令 ${key}`);
  return item;
};
const select = async (count: number) => {
  await renderTabs(false);
  expect(list().dataSource?.length).toBeGreaterThanOrEqual(count);
  await act(async () =>
    list().onSelectChange!(mocks.records.slice(0, count).map((row) => row.identity)),
  );
};

async function browseAll() {
  await renderTabs(false);
  await renderTabs(false);
  await act(async () => action('browse').onClick());
  await renderTabs(false);
}

async function renderTabs(showValue: boolean, resourceKey?: string, revision = resourceKey) {
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <CacheManagementPage
          appNumber="monitor"
          tabKey="cache"
          componentKey="cache"
          context={resourceKey && revision ? { resourceKey, revision } : undefined}
          title="缓存管理"
          active={!showValue}
        />
        <CacheValuePage
          appNumber="monitor"
          tabKey="preview"
          componentKey="value"
          title="缓存值"
          billId={mocks.records[0]!.identity}
          active={showValue}
        />
      </QueryClientProvider>,
    ),
  );
}

beforeEach(() => {
  vi.clearAllMocks();
  vi.mocked(cacheApi.listPage).mockReset();
  mocks.can.mockReturnValue(true);
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  root = createRoot(document.createElement('div'));
  client = new QueryClient();
});

afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  vi.unstubAllGlobals();
});

it('目录首屏和刷新只查目录，显式浏览后才同步刷新列表', async () => {
  await renderTabs(false);
  await renderTabs(false);
  expect(list().dataSource).toHaveLength(5);
  expect(list().total).toBe(5);
  expect(list().showPagination).toBe(false);
  expect(list().selectMode).toBeUndefined();
  expect(list().toolbarActions!.map((item) => item.key)).not.toContain('clearAll');
  await act(async () => list().onRefresh!());
  expect(cacheApi.scopeTree).toHaveBeenCalledTimes(2);
  expect(cacheApi.listPage).not.toHaveBeenCalled();
  await act(async () => action('browse').onClick());
  await act(async () => list().onRefresh!());
  expect(cacheApi.scopeTree).toHaveBeenCalledTimes(3);
  expect(cacheApi.listPage).toHaveBeenCalledTimes(2);
});

it.each(['clearAll', 'refresh'])(
  '首屏仍在加载时执行 %s，迟到的旧列表不能覆盖新结果',
  async (command) => {
    type Page = Awaited<ReturnType<typeof cacheApi.listPage>>;
    let finish!: (page: Page) => void;
    const emptyPage = { records: [], pageNum: 1, pageSize: 20, total: 0 };
    vi.mocked(cacheApi.listPage)
      .mockReturnValueOnce(
        new Promise((resolve) => {
          finish = resolve;
        }),
      )
      .mockResolvedValueOnce(emptyPage);
    await browseAll();
    expect(list().loading).toBe(true);
    let done: Promise<unknown> | undefined;
    await act(async () => {
      if (command === 'clearAll') {
        action('clearAll').onClick();
        done = mocks.confirm.mock.calls[0]![0].onConfirm();
      } else {
        list().onRefresh!();
      }
    });
    await act(async () => {
      finish({ ...emptyPage, records: mocks.records.slice(0, 1), total: 1 });
      await done;
    });
    await renderTabs(false);
    expect(list().dataSource).toEqual([]);
    expect(list().loading).toBe(false);
    expect(cacheApi.listPage).toHaveBeenCalledTimes(2);
  },
);

it('仅有列表权限时不能勾选删除，公开条目也不提示可查看', async () => {
  await browseAll();
  mocks.can.mockReturnValue(false);
  const entry = mocks.records[0]!;
  expect(list().isRowSelectable?.(entry)).toBe(false);
  const column = list().columns.find(
    (item) => 'dataIndex' in item && item.dataIndex === 'valueReadable',
  );
  expect(column && 'render' in column && column.render?.(true, entry, 0)).toBe('无权限');
});

it('清空后移除旧选择和过期预览，不在后台发起值查询', async () => {
  await browseAll();
  await select(1);
  expect(list().selectedRowKeys).toHaveLength(1);
  const previewKey = cacheQueryKeys.value(mocks.records[0]!.identity);
  client.setQueryData(previewKey, { items: [{ value: 'old' }] });
  await act(async () => action('clearAll').onClick());
  await act(async () => mocks.confirm.mock.calls[0]![0].onConfirm());
  expect(cacheApi.clearAll).toHaveBeenCalledOnce();
  expect(list().selectedRowKeys).toEqual([]);
  expect(cacheApi.value).not.toHaveBeenCalled();
  expect(client.getQueryData(previewKey)).toBeUndefined();
});

it('跨页删除后重载当前页，并丢弃上一页的旧缓存', async () => {
  await browseAll();
  await select(1);
  const firstPage = client.getQueryCache().find({
    queryKey: cacheQueryKeys.entryLists(),
    exact: false,
  })!.queryKey;
  expect(client.getQueryData(firstPage)).toBeDefined();
  await act(async () => list().onPageChange!(2, 20));
  await act(async () => action('delete').onClick());
  await act(async () => mocks.confirm.mock.calls[0]![0].onConfirm());
  expect(client.getQueryData(firstPage)).toBeUndefined();
  expect(cacheApi.listPage).toHaveBeenCalledTimes(3);
  expect(cacheApi.listPage).toHaveBeenLastCalledWith(expect.objectContaining({ pageNum: 2 }));
});

it('删除时取消未完成的预览，迟到的响应不会恢复旧值，其他条目的快照保持不变', async () => {
  let finish!: (data: CacheValue) => void;
  vi.mocked(cacheApi.value).mockReturnValueOnce(
    new Promise((resolve) => {
      finish = resolve;
    }),
  );
  await renderTabs(true);
  const signal = vi.mocked(cacheApi.value).mock.calls[0]![1];
  await browseAll();
  const previewKey = cacheQueryKeys.value(mocks.records[0]!.identity);
  const otherKey = cacheQueryKeys.value(mocks.records[1]!.identity);
  client.setQueryData(otherKey, { items: [{ value: 'other' }] });
  await select(1);
  await act(async () => action('delete').onClick());
  await act(async () => mocks.confirm.mock.calls[0]![0].onConfirm());
  expect(signal?.aborted).toBe(true);
  await act(async () =>
    finish({
      key: 'entries:0',
      type: 'string',
      truncated: false,
      items: [{ value: 'old', base64: false }],
    }),
  );
  expect(client.getQueryData(previewKey)).toBeUndefined();
  expect(client.getQueryData(otherKey)).toEqual({ items: [{ value: 'other' }] });
  expect(cacheApi.value).toHaveBeenCalledOnce();
  await renderTabs(true);
  expect(cacheApi.value).toHaveBeenCalledTimes(2);
});

it('缓存删除限制选择数量，过期条目不计入实际删除数量', async () => {
  await browseAll();
  const remove = () => action('delete');
  await select(101);
  expect(remove().disabled).toBe(true);
  expect(list().tableNotice?.title).toContain('单次最多选择 100 项');
  await select(100);
  expect(remove().disabled).toBe(false);
  expect(list().tableNotice).toBeUndefined();
  await select(2);
  await act(async () => remove().onClick());
  await act(async () => mocks.confirm.mock.calls[0]![0].onConfirm());
  expect(cacheApi.delete).toHaveBeenCalledOnce();
  expect(vi.mocked(cacheApi.delete).mock.calls[0]![0]).toEqual([
    { storage: 'REDIS', cacheName: 'entries', key: 'entries:0' },
    { storage: 'REDIS', cacheName: 'entries', key: 'entries:1' },
  ]);
  expect(mocks.success).toHaveBeenCalledWith('已删除 1 个缓存条目');
  expect(list().selectedRowKeys).toEqual([]);
});

async function openCategory(key: string) {
  await renderTabs(false, key);
  await renderTabs(false, key);
}

it('从状态页定位后等待完整标识，输入非法、清空或未命中均不遍历', async () => {
  vi.mocked(cacheApi.listPage).mockResolvedValue({
    pageNum: 1,
    pageSize: 20,
    total: 0,
    records: [],
  });
  await openCategory('entries');
  await act(async () => list().onRefresh!());
  for (const value of ['abc', '12345678901234567890', ' ']) {
    await act(async () => list().onQuickSearch!(value));
  }
  expect(cacheApi.listPage).not.toHaveBeenCalled();
  await act(async () => list().onQuickSearch!('9007199254740993123'));
  await renderTabs(false, 'entries');
  expect(cacheApi.listPage).toHaveBeenCalledWith(
    expect.objectContaining({
      scopeType: 'CACHE',
      resourceKey: 'entries',
      logicalKey: '9007199254740993123',
      keyword: undefined,
    }),
  );
  await act(async () => list().onQuickSearch!(''));
  expect(cacheApi.listPage).toHaveBeenCalledOnce();
  expect(list().dataSource).toEqual([]);
  await openCategory('options');
  await act(async () => list().onQuickSearch!('MiXeD:*|01'));
  expect(cacheApi.listPage).toHaveBeenLastCalledWith(
    expect.objectContaining({ logicalKey: 'MiXeD:*|01', resourceKey: 'options' }),
  );
});

it('浏览与精确模式分开，重新定位同一类别时清除查询、页码和选择', async () => {
  await openCategory('entries');
  await act(async () => action('browse').onClick());
  await act(async () => list().onQuickSearch!('abc'));
  await act(async () => list().onPageChange!(2, 20));
  await renderTabs(false, 'entries');
  expect(cacheApi.listPage).toHaveBeenLastCalledWith(
    expect.objectContaining({ pageNum: 2, keyword: 'abc', resourceKey: 'entries' }),
  );
  expect(vi.mocked(cacheApi.listPage).mock.lastCall![0]).not.toHaveProperty('logicalKey');
  await act(async () => list().onSelectChange!([mocks.records[0]!.identity]));
  expect(list().selectedRowKeys).toHaveLength(1);
  await renderTabs(false, 'entries', 'next');
  expect(list().selectedRowKeys).toEqual([]);
  expect(list().pageNum).toBe(1);
  expect(list().dataSource).toEqual([]);
  expect(cacheApi.listPage).toHaveBeenCalledTimes(3);
});

it('固定快照只查询指定目录，未知入口停留目录', async () => {
  await openCategory('missing');
  expect(cacheApi.listPage).not.toHaveBeenCalled();
  expect(action('browse').label).toBe('浏览全部条目');
  await openCategory('params');
  expect(cacheApi.listPage).toHaveBeenCalledOnce();
  expect(cacheApi.listPage).toHaveBeenCalledWith(
    expect.objectContaining({ scopeType: 'CACHE', resourceKey: 'params' }),
  );
  expect(list().onQuickSearch).toBeUndefined();
  expect(list().showPagination).toBe(false);
});

it('整类清理只传已登记缓存名，重置其预览，保留其他类别和实例', async () => {
  await openCategory('entries');
  await act(async () => list().onQuickSearch!('1'));
  await renderTabs(false, 'entries');
  const keys = [
    'REDIS|entries|entries:0',
    'REDIS|entries|entries:1',
    'REDIS|entries2|entries2:0',
    'REDIS||sm:monitor:instances',
  ].map(cacheQueryKeys.value);
  keys.forEach((key) => client.setQueryData(key, { items: [] }));
  expect(action('clear').permission).toBe('sys:monitor:cache:clear');
  expect(list().toolbarActions!.map((item) => item.key)).not.toContain('clearAll');
  await act(async () => action('clear').onClick());
  const confirmation = mocks.confirm.mock.calls[0]![0];
  expect(confirmation.title).toContain('用户信息');
  expect(confirmation.description).toContain('不受搜索条件');
  expect(cacheApi.clear).not.toHaveBeenCalled();
  await act(async () => confirmation.onConfirm());
  expect(cacheApi.clear).toHaveBeenCalledWith('entries');
  expect(cacheApi.clearAll).not.toHaveBeenCalled();
  expect(keys.map((key) => !!client.getQueryData(key))).toEqual([false, false, true, true]);
  expect(cacheApi.listPage).toHaveBeenCalledTimes(2);
});

it.each([100401, 100403, 100419, 100422])(
  '清理明确拒绝 %i 时不误报部分成功或重新查询',
  async (apiCode) => {
    await openCategory('params');
    vi.mocked(cacheApi.clear).mockRejectedValueOnce(
      new ApiError({ source: 'API', apiCode, message: '请求被拒绝' }),
    );
    await act(async () => action('clear').onClick());
    await act(async () => mocks.confirm.mock.calls[0]![0].onConfirm());
    expect(mocks.fromError).toHaveBeenCalledOnce();
    expect(mocks.warning).not.toHaveBeenCalled();
    expect(mocks.success).not.toHaveBeenCalled();
    expect(cacheApi.listPage).toHaveBeenCalledOnce();
  },
);

it('清理结果不确定时关闭原确认、刷新条目且不自动重试', async () => {
  await openCategory('params');
  vi.mocked(cacheApi.clear).mockRejectedValueOnce(new Error('timeout'));
  await act(async () => action('clear').onClick());
  await act(async () => mocks.confirm.mock.calls[0]![0].onConfirm());
  expect(mocks.fromError).toHaveBeenCalledOnce();
  expect(mocks.warning).toHaveBeenCalledOnce();
  expect(mocks.success).not.toHaveBeenCalled();
  expect(cacheApi.listPage).toHaveBeenCalledTimes(2);
  expect(cacheApi.clear).toHaveBeenCalledOnce();
});
