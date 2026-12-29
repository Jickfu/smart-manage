// @vitest-environment jsdom
// 交互测试保留真实组件与 DOM；jsdom 不验收视觉，避免运行时样式触发昂贵的选择器计算。
import { ApiError } from '@/api/ApiError';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { act, createRef, type ComponentProps } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { Button, ConfigProvider, Form, type FormInstance } from 'antd';
import IconSelector from './IconSelector';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import RefSelector, { type RefSelectorFooterContext } from './RefSelector';

type RecordValue = { id: string; name: string };
const record = { id: '1', name: '候选一' };
let root: Root;
let container: HTMLDivElement;
let client: QueryClient;

beforeEach(() => {
  installJsdomBrowserStubs();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
});
afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  container.remove();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});
async function renderSelector(
  props: Partial<ComponentProps<typeof RefSelector<RecordValue>>> = {},
  disabled = false,
) {
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider componentDisabled={disabled} theme={{ zeroRuntime: true }}>
          <RefSelector<RecordValue>
            selectorKey="footer-test"
            fetchFn={async () => ({ records: [record], total: 1 })}
            displayRender={(item) => item.name}
            fieldNames={{ key: 'id', label: 'name' }}
            columns={[{ title: '名称', dataIndex: 'name' }]}
            modalTitle="选择记录"
            trigger={<Button>打开</Button>}
            {...props}
          />
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
}
function getButton(label: string) {
  return [...document.querySelectorAll('button')].find(
    (item) => item.textContent?.replace(/\s/g, '') === label,
  )!;
}
async function click(label: string) {
  const button = getButton(label);
  expect(button).toBeTruthy();
  await act(async () => button.click());
}
async function open() {
  await click('打开');
  await settleQuery();
}
async function settleQuery() {
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
}
function candidateRow() {
  return document.querySelector<HTMLTableRowElement>('tr[data-row-key="1"]')!;
}
async function goToSecondPage() {
  await act(async () =>
    document
      .querySelector<HTMLElement>('.sm-ref-selector-meta [title="2"] [role="button"]')!
      .click(),
  );
}
function deferred<Result>() {
  let resolve!: (result: Result) => void;
  const promise = new Promise<Result>((complete) => {
    resolve = complete;
  });
  return { promise, resolve };
}

it('保存后重查仍在加载的候选，写入前的迟到响应不能覆盖新名称', async () => {
  const first = deferred<{ records: RecordValue[]; total: number }>();
  const fetchFn = vi
    .fn()
    .mockReturnValueOnce(first.promise)
    .mockResolvedValue({ records: [{ ...record, name: '新名称' }], total: 1 });
  await renderSelector({ fetchFn });
  await open();
  expect(fetchFn).toHaveBeenCalledOnce();
  await act(async () => {
    const refresh = refreshEditQueries(client, [['ref-selector', 'footer-test']]);
    first.resolve({ records: [record], total: 1 });
    await refresh;
  });
  await settleQuery();
  expect(fetchFn).toHaveBeenCalledTimes(2);
  expect(candidateRow().textContent).toContain('新名称');
});

it('未加载页的预选项与当前页勾选项合并，不依赖表格缓存中的选中行', async () => {
  const existing = { id: '2', name: '其他页' };
  const onChange = vi.fn();
  const onOpen = vi.fn();
  await renderSelector({ mode: 'multiple', value: [existing], onChange, onOpen });
  await open();
  expect(onOpen).toHaveBeenCalledOnce();
  await act(async () => candidateRow().querySelector<HTMLInputElement>('input')!.click());
  await click('确定');
  expect(onChange).toHaveBeenCalledExactlyOnceWith([existing, record]);
});

it('查询失败时展示安全提示与跟踪号，允许重试恢复', async () => {
  const fetchFn = vi
    .fn()
    .mockRejectedValueOnce(
      new ApiError({
        source: 'NETWORK',
        message: 'private socket detail',
        traceId: 'selector-test-01',
      }),
    )
    .mockResolvedValue({ records: [], total: 0 });
  await renderSelector({ fetchFn });
  await open();
  expect(document.body.textContent).toContain('未能连接到服务器');
  expect(document.body.textContent).toContain('selector-test-01');
  expect(document.body.textContent).not.toContain('private socket detail');
  expect(getButton('确定').disabled).toBe(true);
  await click('重试');
  await settleQuery();
  expect(fetchFn).toHaveBeenCalledTimes(2);
  expect(getButton('确定').disabled).toBe(false);
  expect(document.body.textContent).not.toContain('未能连接到服务器');
});

it('翻页后搜索从第一页开始，取消重开时输入框和请求一起清空', async () => {
  const fetchFn = vi.fn().mockResolvedValue({ records: [record], total: 21 });
  const input = () => document.querySelector<HTMLInputElement>('input[placeholder="快速搜索"]')!;
  await renderSelector({ fetchFn });
  await open();
  await goToSecondPage();
  await settleQuery();
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
      input(),
      '候选',
    );
    input().dispatchEvent(new Event('input', { bubbles: true }));
    input().dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
  });
  await settleQuery();
  expect(fetchFn).toHaveBeenLastCalledWith(
    expect.objectContaining({ pageNum: 1, keyword: '候选' }),
  );
  await click('取消');
  await open();
  expect(input().value).toBe('');
  expect(fetchFn).toHaveBeenLastCalledWith(
    expect.objectContaining({ pageNum: 1, keyword: undefined }),
  );
});

it('取消包含下级后从新范围第一页查询，旧页迟到不能覆盖候选或丢失已选项', async () => {
  const onChange = vi.fn();
  const other = { id: '3', name: '新范围' };
  const previous = deferred<{ records: RecordValue[]; total: number }>();
  const props = {
    mode: 'tree-table-multiple' as const,
    treeData: [{ key: 'company', title: '总部' }],
    defaultTreeKey: 'company',
    onChange,
  };
  const fetchFn = vi
    .fn()
    .mockResolvedValueOnce({ records: [record], total: 22 })
    .mockReturnValue(previous.promise);
  await renderSelector({ ...props, selectorKey: ['user', true], fetchFn });
  await open();
  expect(
    document.querySelector('.sm-ref-selector-meta')?.textContent?.match(/共 22 条/g),
  ).toHaveLength(1);
  await act(async () => candidateRow().click());
  await goToSecondPage();
  expect(fetchFn).toHaveBeenLastCalledWith(expect.objectContaining({ pageNum: 2 }));

  const narrowed = vi.fn().mockResolvedValue({ records: [other], total: 1 });
  await renderSelector({ ...props, selectorKey: ['user', false], fetchFn: narrowed });
  await settleQuery();
  expect(narrowed).toHaveBeenCalledExactlyOnceWith(
    expect.objectContaining({ pageNum: 1, parentId: 'company' }),
  );
  previous.resolve({ records: [{ id: '2', name: '旧范围' }], total: 22 });
  await settleQuery();
  expect(document.body.textContent).not.toContain('旧范围');
  await act(async () =>
    document.querySelector<HTMLTableRowElement>('tr[data-row-key="3"]')!.click(),
  );
  await click('确定');
  expect(onChange).toHaveBeenCalledExactlyOnceWith([record, other]);
});

it('末页请求失败后重试时总数缩减，回到最后一个有效页', async () => {
  const fetchFn = vi
    .fn()
    .mockResolvedValueOnce({ records: [record], total: 21 })
    .mockRejectedValueOnce(new Error('末页读取失败'))
    .mockResolvedValueOnce({ records: [], total: 20 })
    .mockResolvedValue({ records: [record], total: 20 });
  await renderSelector({ fetchFn });
  await open();
  await goToSecondPage();
  await settleQuery();
  await click('重试');
  await settleQuery();
  await settleQuery();
  expect(fetchFn.mock.calls.map(([params]) => params.pageNum)).toEqual([1, 2, 2, 1]);
  expect(candidateRow()).toBeTruthy();
});

it('表单标签和校验定位指向可聚焦的实际引用和图标控件', async () => {
  const formRef = createRef<FormInstance>();
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true }}>
          <Form name="app" ref={formRef}>
            <Form.Item label="所属域" name="domain">
              <RefSelector<RecordValue>
                selectorKey="app-domain"
                fetchFn={vi.fn()}
                displayRender={(item) => item.name}
                fieldNames={{ key: 'id', label: 'name' }}
                columns={[{ title: '名称', dataIndex: 'name' }]}
                modalTitle="选择所属域"
              />
            </Form.Item>
            <Form.Item label="图标" name="icon">
              <IconSelector />
            </Form.Item>
          </Form>
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
  for (const field of ['domain', 'icon']) {
    const control = container.querySelector<HTMLLabelElement>(`label[for="app_${field}"]`)!.control;
    expect(control).toBeTruthy();
    await act(async () => formRef.current!.focusField(field));
    expect(document.activeElement).toBe(control);
  }
});

it('键盘可移除其他页暂存项，Escape 取消恢复触发器焦点和原值', async () => {
  const onChange = vi.fn();
  await renderSelector({ mode: 'multiple', value: [{ id: '2', name: '其他页' }], onChange });
  const trigger = getButton('打开');
  trigger.focus();
  await open();
  const remove = document.querySelector<HTMLButtonElement>('button[aria-label="移除其他页"]')!;
  remove.focus();
  expect(document.activeElement).toBe(remove);
  await act(async () => remove.click());
  expect(document.body.textContent).toContain('已选 0 项');
  await act(async () => window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' })));
  expect(document.querySelector('[role="dialog"]')).toBeNull();
  expect(document.activeElement).toBe(trigger);
  expect(onChange).not.toHaveBeenCalled();
  await open();
  expect(document.body.textContent).toContain('已选 1 项');
});

it('候选有缓存但刷新被拒时，阻断已开始的确认与新的自定义确认，重试成功才能提交', async () => {
  const onChange = vi.fn();
  const confirmation = deferred<void>();
  const onConfirm = vi.fn().mockReturnValueOnce(confirmation.promise);
  const fetchFn = vi.fn().mockResolvedValue({ records: [record], total: 1 });
  let context!: RefSelectorFooterContext<RecordValue>;
  await renderSelector({
    onChange,
    onConfirm,
    fetchFn,
    footer: (current) => {
      context = current;
      return null;
    },
  });
  await open();
  await act(async () => candidateRow().click());
  let result!: Promise<boolean>;
  await act(async () => {
    result = context.confirm();
  });
  fetchFn.mockRejectedValueOnce(new ApiError({ source: 'HTTP', httpStatus: 403, message: '拒绝' }));
  await act(async () => client.invalidateQueries());
  await settleQuery();
  expect(getButton('重试')).toBeTruthy();
  await act(async () => confirmation.resolve());
  expect(await result).toBe(false);
  await act(async () => {
    expect(await context.confirm()).toBe(false);
  });
  expect(onChange).not.toHaveBeenCalled();
  expect(onConfirm).toHaveBeenCalledOnce();
  await click('重试');
  await settleQuery();
  await act(async () => {
    expect(await context.confirm()).toBe(true);
  });
  expect(onChange).toHaveBeenCalledExactlyOnceWith(record);
});

it('keeps default confirmation and cancellation semantics', async () => {
  const onChange = vi.fn();
  await renderSelector({ onChange });
  await open();
  await act(async () => candidateRow().click());
  await click('取消');
  expect(onChange).not.toHaveBeenCalled();
  await open();
  await act(async () => candidateRow().click());
  await click('确定');
  expect(onChange).toHaveBeenCalledExactlyOnceWith(record);
});

it.each(['button', 'double-click'] as const)(
  'uses the same async confirmation for %s and retains selection on rejection',
  async (entry) => {
    const onChange = vi.fn();
    let context!: RefSelectorFooterContext<RecordValue>;
    let rejectConfirm!: (reason: Error) => void;
    const onConfirm = vi.fn(
      () =>
        new Promise<void>((_resolve, reject) => {
          rejectConfirm = reject;
        }),
    );
    const footer = (current: RefSelectorFooterContext<RecordValue>) => {
      context = current;
      return (
        <Button loading={current.confirming} onClick={() => void current.confirm()}>
          业务确认
        </Button>
      );
    };
    await renderSelector({ onChange, onConfirm, footer });
    await open();
    await act(async () => candidateRow().click());
    expect(context.selectedRecords).toEqual([record]);
    if (entry === 'button') await click('业务确认');
    else
      await act(async () =>
        candidateRow().dispatchEvent(new MouseEvent('dblclick', { bubbles: true })),
      );
    expect(context.confirming).toBe(true);
    expect(onConfirm).toHaveBeenCalledExactlyOnceWith([record]);
    await act(async () => {
      window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
      context.cancel();
      context.clearSelection();
      await context.confirm();
    });
    expect(document.querySelector('[role="dialog"]')).toBeTruthy();
    expect(context.selectedRecords).toEqual([record]);
    expect(onConfirm).toHaveBeenCalledTimes(1);
    await act(async () => rejectConfirm(new Error('业务失败')));
    expect(context.confirming).toBe(false);
    expect(onChange).not.toHaveBeenCalled();
    expect(context.selectedRecords).toEqual([record]);
    onConfirm.mockImplementation(async () => undefined);
    await click('业务确认');
    expect(onChange).toHaveBeenCalledExactlyOnceWith(record);
  },
);

it('supports multiple selection, veto, clear and save-time revocation of an open portal', async () => {
  let context!: RefSelectorFooterContext<RecordValue>;
  const onChange = vi.fn();
  const onConfirm = vi.fn().mockResolvedValue(false);
  const props = {
    mode: 'multiple' as const,
    onChange,
    onConfirm,
    footer: (current: RefSelectorFooterContext<RecordValue>) => {
      context = current;
      return null;
    },
  };
  await renderSelector(props);
  await open();
  await act(async () => candidateRow().click());
  await act(async () => {
    expect(await context.confirm()).toBe(false);
  });
  expect(onChange).not.toHaveBeenCalled();
  await act(async () => context.clearSelection());
  expect(context.selectedRecords).toEqual([]);
  await act(async () => candidateRow().click());
  await renderSelector(props, true);
  await act(async () => {
    expect(await context.confirm()).toBe(false);
  });
  expect(onConfirm).toHaveBeenCalledTimes(1);
  expect(onChange).not.toHaveBeenCalled();
});

it('does not submit a stale async result after disabling and re-enabling the selector', async () => {
  const onChange = vi.fn();
  let complete!: () => void;
  let context!: RefSelectorFooterContext<RecordValue>;
  const onConfirm = vi.fn(
    () =>
      new Promise<void>((resolve) => {
        complete = resolve;
      }),
  );
  const props = {
    onChange,
    onConfirm,
    footer: (current: RefSelectorFooterContext<RecordValue>) => {
      context = current;
      return null;
    },
  };
  await renderSelector(props);
  await open();
  await act(async () => candidateRow().click());
  let result!: Promise<boolean>;
  await act(async () => {
    result = context.confirm();
  });
  await renderSelector(props, true);
  await renderSelector(props, false);
  await act(async () => complete());
  expect(await result).toBe(false);
  expect(onChange).not.toHaveBeenCalled();
});

it('revokes an in-flight selection commit when the owning page unmounts', async () => {
  const onChange = vi.fn();
  let complete!: () => void;
  let context!: RefSelectorFooterContext<RecordValue>;
  await renderSelector({
    onChange,
    onConfirm: () =>
      new Promise<void>((resolve) => {
        complete = resolve;
      }),
    footer: (current) => {
      context = current;
      return null;
    },
  });
  await open();
  let result!: Promise<boolean>;
  await act(async () => {
    result = context.confirm();
  });
  await act(async () => root.render(<div />));
  await act(async () => complete());
  expect(await result).toBe(false);
  expect(onChange).not.toHaveBeenCalled();
});
