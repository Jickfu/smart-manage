// @vitest-environment jsdom
import { act, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { App, ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { OperationConfirmProvider } from '@/domain/common/component/OperationConfirmProvider';
import * as fileApi from '@/domain/common/fileArtifactApi';
import { useUserStore } from '@/stores/user';
import { billExchangeApi } from './api';
import { copyColumns, moveColumn, validateColumns } from './columnMapping';
import BillImportDialog from './BillImportDialog';
import BillExchangeActions from './BillExchangeActions';

const revision = { objectKey: 'demo.office.travel', publishedVersion: 4, expectedOrgId: '51' };
const columns = [
  { key: 'group', title: '分组', description: '分组标识', required: true },
  { key: 'head.amount', title: '金额', description: '申请金额', required: false },
  { key: 'expense.amount', title: '明细金额', description: '费用明细金额', required: false },
];
const result = {
  pending: false,
  committedRows: [],
  total: 1,
  success: 1,
  failed: 0,
  errors: [],
  warnings: [],
};
const imported = vi.fn(async () => {});
const close = vi.fn();
let host: HTMLDivElement;
let root: Root;
let client: QueryClient;

beforeEach(() => {
  installJsdomBrowserStubs();
  useUserStore.getState().setUserInfo({
    id: '1',
    name: '申请人',
    username: 'user',
    currentOrgId: '51',
    themeColor: '',
    assignments: [],
    administrator: false,
    avatar: '',
  });
  localStorage.clear();
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
  vi.spyOn(billExchangeApi, 'columns').mockResolvedValue({ columns, limit: 500, maxColumns: 64 });
});
afterEach(async () => {
  await act(async () => root.unmount());
  host.remove();
  client.clear();
  localStorage.clear();
  useUserStore.getState().clearUser();
  vi.restoreAllMocks();
  vi.clearAllMocks();
  vi.unstubAllGlobals();
});
async function render(content: ReactNode) {
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider
          theme={{ zeroRuntime: true, token: { motion: false } }}
          button={{ autoInsertSpace: false }}
        >
          <App>
            <OperationConfirmProvider>{content}</OperationConfirmProvider>
          </App>
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
}
async function waitFor(check: () => void) {
  const deadline = Date.now() + 5000;
  for (;;) {
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, 10));
    });
    try {
      check();
      return;
    } catch (error) {
      if (Date.now() >= deadline) throw error;
    }
  }
}
const button = (label: string) =>
  [...document.querySelectorAll('button')].find((item) => item.textContent === label);
const click = (item: HTMLElement) => act(async () => item.click());
function deferred<Value>() {
  let resolve!: (value: Value) => void;
  const promise = new Promise<Value>((accept) => {
    resolve = accept;
  });
  return { promise, resolve };
}
async function upload(file: File) {
  const input = () => document.querySelector<HTMLInputElement>('input[type="file"]');
  await waitFor(() => expect(input()).not.toBeNull());
  Object.defineProperty(input()!, 'files', { configurable: true, value: [file] });
  await act(async () => {
    input()!.dispatchEvent(new Event('change', { bubbles: true }));
  });
  await waitFor(() => expect(button('预检')?.disabled).toBe(false));
}

it('列映射保留顺序，强制包含必选列，按去首尾空格后的标题判重', () => {
  const draft = copyColumns(columns, [
    { key: 'expense.amount', title: ' 申请金额 ' },
    { key: 'head.amount', title: '申请金额' },
  ]);
  expect(draft.map((row) => row.key)).toEqual(['expense.amount', 'head.amount', 'group']);
  expect(validateColumns(draft).invalid).toEqual(new Set(['head.amount', 'expense.amount']));
  draft[0]!.selected = false;
  const changed = validateColumns(moveColumn(draft, 2, -1));
  expect(changed.invalid.size).toBe(0);
  expect(changed.columns).toEqual([
    { key: 'group', title: '分组' },
    { key: 'head.amount', title: '申请金额' },
  ]);
});

it('仅允许导出时，勾选和筛选范围锁定在打开弹框时，导出当前字段顺序', async () => {
  const download = vi.spyOn(fileApi, 'downloadFileArtifact').mockResolvedValue();
  const send = vi
    .spyOn(billExchangeApi, 'export')
    .mockResolvedValue({ id: '42', originalName: '结果.xlsx', expiresAt: '' });
  const view = (ids: string[]) => (
    <BillExchangeActions
      revision={revision}
      name="差旅"
      onImported={imported}
      canImport={false}
      canExport
      params={{ pageNum: 1, pageSize: 10000, keyword: '国内' }}
      ids={ids}
    />
  );
  await render(view(['10', '20']));
  expect(button('导入')).toBeUndefined();
  await click(button('按导出模板导出')!);
  await waitFor(() => expect(button('导出')).toBeDefined());
  await render(view([]));
  await click(document.querySelector('button[aria-label="上移明细金额"]')!);
  await click(document.querySelector('input[aria-label="选择金额"]')!);
  await click(button('导出')!);
  await waitFor(() => expect(download).toHaveBeenCalledOnce());
  expect(send.mock.calls[0]?.[0]).toEqual({
    ...revision,
    keyword: '国内',
    ids: ['10', '20'],
    pageNum: 1,
    pageSize: 10000,
    layout: 'EXPORT_TEMPLATE',
    columns: [
      { key: 'group', title: '分组' },
      { key: 'expense.amount', title: '明细金额' },
    ],
  });
});

it('导出权限被收回后，后台生成的文件不会再自动下载', async () => {
  const pending = deferred<fileApi.FileArtifactReference>();
  const send = vi.spyOn(billExchangeApi, 'export').mockReturnValue(pending.promise);
  const download = vi.spyOn(fileApi, 'downloadFileArtifact').mockResolvedValue();
  const view = (canExport: boolean) => (
    <BillExchangeActions
      revision={revision}
      name="差旅"
      onImported={imported}
      canImport={false}
      canExport={canExport}
      params={{ pageNum: 1, pageSize: 20 }}
    />
  );
  await render(view(true));
  await click(button('按导出模板导出')!);
  await waitFor(() => expect(button('导出')).toBeDefined());
  await click(button('导出')!);
  expect(send).toHaveBeenCalledOnce();
  await render(view(false));
  await act(async () => {
    pending.resolve({ id: '42', originalName: '结果.xlsx', expiresAt: '' });
    await pending.promise;
  });
  expect(download).not.toHaveBeenCalled();
});

it('模板超宽时先选择字段，必选列不能移除', async () => {
  vi.mocked(billExchangeApi.columns).mockResolvedValue({ columns, limit: 500, maxColumns: 2 });
  await render(
    <BillImportDialog name="出差申请" revision={revision} onCancel={close} onImported={imported} />,
  );
  await waitFor(() => expect(document.body.textContent).toContain('最多选择 2 列'));
  expect(button('确定')?.disabled).toBe(true);
  expect(document.querySelector<HTMLInputElement>('input[aria-label="选择分组"]')?.disabled).toBe(
    true,
  );
  await click(document.querySelector('input[aria-label="选择金额"]')!);
  await click(button('确定')!);
  await waitFor(() => expect(document.body.textContent).toContain('设置模板字段（2）'));
});

it('导入期间切换组织保留原回执，不刷新新组织列表', async () => {
  const pending = deferred<typeof result>();
  vi.spyOn(billExchangeApi, 'check').mockResolvedValue(result);
  const send = vi.spyOn(billExchangeApi, 'import').mockReturnValue(pending.promise);
  await render(
    <BillImportDialog name="出差申请" revision={revision} onCancel={close} onImported={imported} />,
  );
  await upload(new File(['demo'], '申请.xlsx'));
  await click(button('预检')!);
  await waitFor(() => expect(button('确认导入')).toBeDefined());
  await click(button('确认导入')!);
  expect(send).toHaveBeenCalledOnce();
  await act(async () => {
    const state = useUserStore.getState();
    state.setUserInfo({ ...state.userInfo!, currentOrgId: '52' });
  });
  await act(async () => {
    pending.resolve(result);
    await pending.promise;
  });
  expect(localStorage.key(0)).toContain(':51:');
  expect(imported).not.toHaveBeenCalled();
  expect(close).not.toHaveBeenCalled();
});

it('初始化固定列，预检和写入共用文件和请求号，结果未知只重试原请求', async () => {
  const file = new File(['demo'], '项目.xlsx');
  const check = vi.fn().mockResolvedValue(result);
  const submit = vi.fn().mockRejectedValueOnce(new Error('超时')).mockResolvedValue(result);
  await render(
    <BillImportDialog
      name="项目"
      revision={revision}
      onCancel={close}
      onImported={imported}
      initialization={{ check, import: submit }}
    />,
  );
  await upload(file);
  expect(document.body.textContent).not.toContain('设置模板字段');
  expect(document.body.textContent).toContain('不覆盖已有资料');
  await click(button('预检')!);
  await waitFor(() => expect(button('确认导入')).toBeDefined());
  expect(submit).not.toHaveBeenCalled();
  await click(button('确认导入')!);
  await waitFor(() => expect(button('重试原请求')).toBeDefined());
  expect(localStorage.length).toBe(1);
  expect(submit.mock.calls[0]![0]).toBe(check.mock.calls[0]![0]);
  expect(check.mock.calls[0]![0]).toMatchObject({
    file,
    options: { ...revision, layout: 'IMPORT_TEMPLATE' },
  });
  await click(button('重试原请求')!);
  await waitFor(() => expect(imported).toHaveBeenCalledOnce());
  expect(submit.mock.calls[1]![0]).toBe(submit.mock.calls[0]![0]);
  expect(localStorage.length).toBe(0);
  expect(close).toHaveBeenCalledOnce();
});

it('预检行错误阻断写入，返回允许更换文件且不会登记导入回执', async () => {
  vi.spyOn(billExchangeApi, 'check').mockResolvedValue({
    ...result,
    success: 0,
    failed: 1,
    errors: ['第 3 行项目编码不存在'],
  });
  const submit = vi.spyOn(billExchangeApi, 'import');
  await render(
    <BillImportDialog name="出差申请" revision={revision} onCancel={close} onImported={imported} />,
  );
  await upload(new File(['demo'], '申请.xlsx'));
  await click(button('预检')!);
  await waitFor(() => expect(document.body.textContent).toContain('第 3 行项目编码不存在'));
  expect(button('确认导入')).toBeUndefined();
  expect(submit).not.toHaveBeenCalled();
  expect(localStorage.length).toBe(0);
  await click(button('返回修改')!);
  await waitFor(() => expect(button('预检')).toBeDefined());
});

it('重新打开只查询原组织和对象下的回执，并使用原发布版本', async () => {
  const requestId = 'a99a5c89-6990-401f-b969-c212e1c4844a';
  localStorage.setItem('sm:bill-import:1:51:demo.office.travel:' + requestId, '2');
  localStorage.setItem('sm:bill-import:1:52:demo.office.travel:' + requestId, '6');
  const query = vi.spyOn(billExchangeApi, 'result').mockResolvedValue(result);
  await render(
    <BillImportDialog name="出差申请" revision={revision} onCancel={close} onImported={imported} />,
  );
  await click(button('查询导入结果')!);
  await waitFor(() => expect(imported).toHaveBeenCalledOnce());
  expect(query).toHaveBeenCalledWith({ ...revision, publishedVersion: 2, requestId });
  expect(localStorage.length).toBe(1);
  expect(localStorage.key(0)).toContain(':52:');
});
