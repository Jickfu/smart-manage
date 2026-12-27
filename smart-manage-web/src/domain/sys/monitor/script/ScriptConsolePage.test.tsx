// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { EditorView } from '@codemirror/view';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import { useWorkbenchStore } from '@/stores/workbench';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import ScriptConsolePage from './ScriptConsolePage';
import { scriptQueryKeys } from './queryKeys';
import { scriptAccess } from './permissions';
import { scriptTemplates } from './scriptTemplates';

const mocks = vi.hoisted(() => ({
  confirm: vi.fn(({ onConfirm }: { onConfirm: () => void }) => onConfirm()),
  feedback: { warning: vi.fn(), fromError: vi.fn() },
  detail: vi.fn(),
  execute: vi.fn(),
  listPage: vi.fn(),
  logListPage: vi.fn(),
}));
vi.mock('./api', () => ({ scriptApi: mocks }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => mocks.feedback,
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => mocks.confirm,
}));
// 保留真实 CodeMirror 和执行入口，选择器只负责传递选择值和清空事件。
vi.mock('antd', async (importOriginal) => ({
  ...(await importOriginal<typeof import('antd')>()),
  Select: ({
    className,
    showSearch,
    onPopupScroll,
    value,
    onChange,
    options,
  }: {
    className: string;
    showSearch?: { onSearch: (keyword: string) => void };
    onPopupScroll?: () => void;
    value?: string;
    onChange: (id?: string) => void;
    options: { value: string; label: string }[];
  }) => (
    <select
      className={className}
      onScroll={onPopupScroll}
      onKeyDown={(event) => showSearch?.onSearch(event.key)}
      value={value ?? ''}
      onChange={(event) => onChange(event.target.value || undefined)}
    >
      <option value="" />
      {options.map((option) => (
        <option key={option.value} value={option.value}>
          {option.label}
        </option>
      ))}
    </select>
  ),
}));

let root: Root;
let container: HTMLDivElement;
let client: QueryClient;
let editor: EditorView;
let saved: HTMLSelectElement;
let resolveFirst: (detail: { content: string }) => void;
let rejectFirst: (error: Error) => void;

beforeEach(async () => {
  vi.clearAllMocks();
  installJsdomBrowserStubs();
  // jsdom 无法计算编辑器文字区域尺寸；正文、选择区和快捷键仍由 CodeMirror 处理。
  vi.spyOn(EditorView.prototype, 'requestMeasure').mockImplementation(() => {});
  mocks.detail.mockImplementation((id: string) =>
    id === 'first'
      ? new Promise((resolve, reject) => {
          resolveFirst = resolve;
          rejectFirst = reject;
        })
      : Promise.resolve({ content: 'second' }),
  );
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  client = new QueryClient({ defaultOptions: { queries: { staleTime: Infinity } } });
  client.setQueryData(['current-user-permissions', scriptAccess.prefix], ['*']);
  client.setQueryData(scriptQueryKeys.options(''), {
    pages: [
      {
        pageNum: 1,
        pageSize: 30,
        total: 2,
        records: ['first', 'second'].map((id) => ({ id, name: id, number: id })),
      },
    ],
    pageParams: [1],
  });
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ScriptConsolePage
          appNumber="monitor"
          componentKey="script"
          tabKey="script"
          title="脚本"
          active
        />
      </QueryClientProvider>,
    ),
  );
  editor = EditorView.findFromDOM(container.querySelector<HTMLElement>('.cm-editor')!)!;
  saved = container.querySelector<HTMLSelectElement>('.sm-script-console-saved')!;
});

afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  container.remove();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

async function select(value: string, control = saved) {
  await act(async () => {
    control.value = value;
    control.dispatchEvent(new Event('change', { bubbles: true }));
  });
}

async function click(label: string) {
  const button = [...container.querySelectorAll('button')].find(
    (item) => item.textContent?.replace(/\s/g, '') === label,
  )!;
  await act(async () => button.click());
}

it('空白选区通过按钮和快捷键执行都只提示输入', async () => {
  await act(async () =>
    editor.dispatch({
      changes: { from: 0, to: editor.state.doc.length, insert: 'alpha\n  \nomega' },
      selection: { anchor: 5, head: 9 },
    }),
  );
  await click('执行');
  await act(async () => {
    editor.contentDOM.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'e', ctrlKey: true, bubbles: true }),
    );
  });
  expect(mocks.feedback.warning).toHaveBeenCalledTimes(2);
  expect(mocks.confirm).not.toHaveBeenCalled();
  expect(mocks.execute).not.toHaveBeenCalled();
});

it.each(['success', 'error'])('旧脚本请求 %s 不覆盖新选择或触发过时提示', async (outcome) => {
  await select('first');
  await select('second');
  await act(async () => {
    if (outcome === 'success') resolveFirst({ content: 'first' });
    else rejectFirst(new Error('旧请求失败'));
  });
  expect(saved.value).toBe('second');
  expect(editor.state.doc.toString()).toBe('second');
  expect(mocks.feedback.fromError).not.toHaveBeenCalled();
});

it.each(['清除选择', '清空', '手工编辑', '载入模板'] as const)(
  '%s 后作废未完成的详情请求',
  async (action) => {
    const before = editor.state.doc.toString();
    await select('first');
    if (action === '清除选择') await select('');
    if (action === '清空') await click('清空');
    if (action === '手工编辑')
      await act(async () =>
        editor.dispatch({ changes: { from: 0, to: editor.state.doc.length, insert: 'draft' } }),
      );
    if (action === '载入模板')
      await select(
        scriptTemplates[0]!.key,
        container.querySelector<HTMLSelectElement>('.sm-script-console-template')!,
      );
    await act(async () => resolveFirst({ content: 'first' }));
    expect(mocks.detail).toHaveBeenCalledTimes(1);
    expect(saved.value).toBe('');
    expect(editor.state.doc.toString()).toBe(
      { 清除选择: before, 清空: '', 手工编辑: 'draft', 载入模板: scriptTemplates[0]!.content }[
        action
      ],
    );
  },
);

it('当前请求失败有反馈，保留此前脚本与正文', async () => {
  await select('second');
  await select('first');
  const error = new Error('加载失败');
  await act(async () => rejectFirst(error));
  expect(mocks.feedback.fromError).toHaveBeenCalledWith(error, '脚本加载失败');
  expect(saved.value).toBe('second');
  expect(editor.state.doc.toString()).toBe('second');
});

it('脚本选择器按关键字向服务端查询并滚动加载下一页', async () => {
  mocks.listPage.mockImplementation(({ pageNum }) =>
    Promise.resolve({
      pageNum,
      pageSize: 30,
      total: 31,
      records: [{ id: String(pageNum), name: '第' + pageNum + '页脚本', number: 'archive' }],
    }),
  );
  await act(async () => {
    saved.dispatchEvent(new KeyboardEvent('keydown', { key: '归档', bubbles: true }));
  });
  await vi.waitFor(() => expect(saved.textContent).toContain('第1页脚本'));
  expect(mocks.listPage).toHaveBeenCalledWith({ pageNum: 1, pageSize: 30, keyword: '归档' });
  await act(async () => {
    saved.dispatchEvent(new Event('scroll'));
  });
  await vi.waitFor(() => expect(saved.textContent).toContain('第2页脚本'));
  expect(mocks.listPage).toHaveBeenCalledWith({ pageNum: 2, pageSize: 30, keyword: '归档' });
  expect(mocks.detail).not.toHaveBeenCalled();
});

it('超时后定位唯一记录，查询不会再次执行脚本', async () => {
  mocks.execute.mockRejectedValueOnce(new ApiError({ source: 'TIMEOUT', message: '响应超时' }));
  await click('执行');
  await vi.waitFor(() => expect(container.textContent).toContain('执行结果待核实'));
  const requestId = mocks.execute.mock.calls[0]![1];
  const createTime = '2026-12-08 11:15:00';
  const open = vi.spyOn(useWorkbenchStore.getState(), 'openBillTab').mockImplementation(vi.fn());
  mocks.logListPage
    .mockResolvedValueOnce({ records: [] })
    .mockResolvedValueOnce({ records: [{ id: '91', createTime, requestId }] });
  await click('查看记录');
  expect(open).not.toHaveBeenCalled();
  await click('查看记录');
  expect(mocks.logListPage).toHaveBeenCalledWith({ requestId, pageNum: 1, pageSize: 2 });
  expect(open).toHaveBeenCalledWith('monitor', expect.any(String), '91', expect.anything(), {
    createTime,
  });
  expect(mocks.execute).toHaveBeenCalledTimes(1);
  expect(mocks.feedback.fromError).not.toHaveBeenCalled();
});

it('审计写入异常明确展示业务已提交的结果', async () => {
  mocks.execute.mockImplementationOnce((_form, requestId) =>
    Promise.resolve({
      requestId,
      status: 'SUCCESS',
      transactionResult: 'COMMITTED',
      executeDuration: 10,
      auditFailed: true,
      output: '写入完成',
    }),
  );
  await click('执行');
  await vi.waitFor(() => expect(container.textContent).toContain('执行记录更新失败'));
  expect(container.textContent).toContain('已提交');
  expect(container.textContent).toContain('写入完成');
});
