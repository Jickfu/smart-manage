// @vitest-environment jsdom
import { act, type ComponentProps } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import ListPage from './ListPage';
import { useListSelection } from './useListSelection';

let root: Root;
let container: HTMLElement;
let client: QueryClient;
const selected = vi.fn();

function TestList({
  page = 1,
  scope = 'default',
  total = 4,
  blocked = false,
  radio = false,
  disabled,
  fetching = false,
  updatedAt = total,
  version = 11,
  error,
  onQuickSearch,
}: {
  page?: number;
  scope?: string;
  total?: number;
  blocked?: boolean;
  radio?: boolean;
  disabled?: string;
  fetching?: boolean;
  updatedAt?: number;
  version?: number;
  error?: Error;
  onQuickSearch?: (keyword: string) => void;
}) {
  const records =
    page === 1
      ? [
          { id: 'one', version },
          { id: 'two', version: 22 },
        ]
      : [
          { id: 'three', version: 33 },
          { id: 'four', version: 44 },
        ];
  const selection = useListSelection(records, {
    key: scope,
    total: fetching ? undefined : total,
    updatedAt,
    blocked,
  });
  return (
    <ListPage
      title="选择测试"
      error={error}
      onQuickSearch={onQuickSearch}
      filterContent={onQuickSearch && <span>筛选条件</span>}
      pageNum={page}
      total={total}
      pageSize={2}
      rowKey="id"
      columns={[{ dataIndex: 'id', title: '编码', ellipsis: true }]}
      dataSource={records}
      selectMode={radio ? 'radio' : 'checkbox'}
      selectedRowKeys={selection.selectedRowKeys}
      onSelectChange={selection.setSelectedRowKeys}
      isRowSelectable={disabled ? (record) => record.id !== disabled : undefined}
      onDelete={async () => {
        expect(selection.selectedIds).toEqual(selection.selectedRecords.map((record) => record.id));
        expect(selection.singleSelectedRecord).toBe(
          selection.selectedIds.length === 1 ? selection.selectedRecords[0] : undefined,
        );
        const failures = await selected(selection.selectedRecords);
        if (failures) selection.retainFailed(failures);
      }}
      onRefresh={() => undefined}
    />
  );
}

async function render(props: ComponentProps<typeof TestList> = {}) {
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <TestList {...props} />
      </QueryClientProvider>,
    ),
  );
}

beforeEach(() => {
  installJsdomBrowserStubs();
  client = new QueryClient();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  selected.mockClear();
});
afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  container.remove();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

async function click(selector: string) {
  const target = container.querySelector<HTMLElement>(selector);
  expect(target).toBeTruthy();
  await act(async () => target!.click());
}
async function command(label: string) {
  const target = [...container.querySelectorAll('button')].find(
    (button) => button.textContent?.replace(/\s/g, '') === label,
  );
  expect(target).toBeTruthy();
  await act(async () => target!.click());
}

it('跨页勾选、行点击与表头选取范围一致，命令能取得每一页已选记录的版本', async () => {
  await render();
  await click('tr[data-row-key="one"] input[type=checkbox]');
  await render({ page: 2 });
  await click('tr[data-row-key="three"] input[type=checkbox]');
  expect(container.textContent).toContain('已选 2 条');
  await click('thead input[type=checkbox]');
  expect(container.textContent).toContain('已选 3 条');
  await click('thead input[type=checkbox]');
  expect(container.textContent).toContain('已选 1 条');
  await click('tr[data-row-key="four"]');
  await command('删除');
  expect(selected).toHaveBeenCalledWith([
    { id: 'one', version: 11 },
    { id: 'four', version: 44 },
  ]);
  await render();
  await click('tr[data-row-key="one"]');
  expect(container.textContent).toContain('已选 1 条');
  await command('清空选择');
  expect(container.textContent).not.toContain('已选');
});

it('表头全选只处理当前页可选记录，行点击不能把禁用项加入跨页命令', async () => {
  await render();
  await click('tr[data-row-key="one"]');
  await render({ page: 2, disabled: 'four' });
  await click('thead input[type=checkbox]');
  await click('tr[data-row-key="four"]');
  await command('删除');
  expect(selected).toHaveBeenLastCalledWith([
    { id: 'one', version: 11 },
    { id: 'three', version: 33 },
  ]);
  await click('thead input[type=checkbox]');
  await command('删除');
  expect(selected).toHaveBeenLastCalledWith([{ id: 'one', version: 11 }]);
});

it('查询范围变化、总数变化、阻断错误和主动刷新均清空多选', async () => {
  await render();
  await click('tr[data-row-key="one"]');
  await render({ page: 2, scope: 'filtered' });
  expect(container.textContent).not.toContain('已选');
  await click('tr[data-row-key="three"]');
  await render({ scope: 'filtered', total: 3 });
  expect(container.textContent).not.toContain('已选');
  await click('tr[data-row-key="one"]');
  await render({ scope: 'filtered', total: 3, blocked: true });
  expect(container.textContent).not.toContain('已选');
  await render();
  await click('tr[data-row-key="one"]');
  await command('刷新');
  expect(container.textContent).not.toContain('已选');
});

it('辅助查询阻断和重试保留筛选输入及展开状态，但不恢复旧选择', async () => {
  const onQuickSearch = vi.fn();
  await render({ onQuickSearch });
  await click('tr[data-row-key="one"]');
  await click('.sm-list-filter-toggle');
  const search = () => container.querySelector<HTMLInputElement>('.sm-list-filter-search input')!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
      search(),
      '示例',
    );
    search().dispatchEvent(new Event('input', { bubbles: true }));
    search().dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
  });
  expect(onQuickSearch).toHaveBeenCalledWith('示例');
  await render({ onQuickSearch, error: new Error('目录查询失败') });
  expect(container.textContent).toContain('加载失败');
  expect(search().value).toBe('示例');
  expect(container.textContent).toContain('筛选条件');
  await render({ onQuickSearch });
  expect(search().value).toBe('示例');
  expect(container.textContent).toContain('筛选条件');
  expect(container.textContent).not.toContain('已选');
});

it('重访已选行取得新版本，再翻页提交仍使用新版本', async () => {
  await render({ updatedAt: 1 });
  await click('tr[data-row-key="one"]');
  await render({ page: 2, updatedAt: 2 });
  await click('tr[data-row-key="three"]');
  await render({ updatedAt: 3, version: 12 });
  await render({ page: 2, updatedAt: 4 });
  await command('删除');
  expect(selected).toHaveBeenCalledWith([
    { id: 'one', version: 12 },
    { id: 'three', version: 33 },
  ]);
});

it('缓存页刷新期间追加勾选，响应总数变化时清空全部选择', async () => {
  await render({ updatedAt: 1 });
  await click('tr[data-row-key="one"]');
  await render({ page: 2, fetching: true, updatedAt: 0 });
  await click('tr[data-row-key="three"] input[type=checkbox]');
  expect(container.textContent).toContain('已选 2 条');
  await render({ page: 2, total: 3, updatedAt: 2 });
  expect(container.textContent).not.toContain('已选');
});

it('部分删除刷新后只保留明确失败的记录及其新版本，后续总数变化仍能清空选择', async () => {
  await render();
  await click('thead input[type=checkbox]');
  selected.mockReturnValueOnce(['one']);
  await command('删除');
  expect(container.textContent).toContain('已选 1 条');
  await render({ total: 3, version: 12 });
  expect(container.querySelector<HTMLInputElement>('tr[data-row-key="one"] input')?.checked).toBe(
    true,
  );
  await render({ page: 2, total: 3 });
  await command('删除');
  expect(selected).toHaveBeenLastCalledWith([{ id: 'one', version: 12 }]);
  await render({ total: 2 });
  expect(container.textContent).not.toContain('已选');
});

it('列表先渲染新响应、删除回调随后恢复失败项时也能取得新版本', async () => {
  await render({ updatedAt: 1 });
  await click('thead input[type=checkbox]');
  let finishDelete!: (ids: string[]) => void;
  selected.mockReturnValueOnce(
    new Promise<string[]>((resolve) => {
      finishDelete = resolve;
    }),
  );
  await command('删除');
  await render({ total: 3, updatedAt: 2, version: 12 });
  expect(container.textContent).not.toContain('已选');
  await act(async () => finishDelete(['one']));
  await render({ page: 2, total: 3, updatedAt: 3 });
  await command('删除');
  expect(selected).toHaveBeenLastCalledWith([{ id: 'one', version: 12 }]);
});

it('单选仅替换目标，不显示多选清空按钮', async () => {
  await render({ radio: true });
  await click('tr[data-row-key="one"]');
  await click('tr[data-row-key="two"]');
  expect(container.textContent).not.toContain('清空选择');
  await command('删除');
  expect(selected).toHaveBeenCalledWith([{ id: 'two', version: 22 }]);
});
