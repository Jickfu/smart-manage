// @vitest-environment jsdom
import { act, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { App, ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { printApi, type PrintDesign, type PrintTemplate } from './api';
import * as designFile from '../delivery/designFile';
import * as graphics from './graphics';
import PrintTemplates from './PrintTemplates';
import { OperationConfirmProvider } from '@/domain/common/component/OperationConfirmProvider';

vi.mock('@/domain/common/component/AppModal', () => ({
  default: ({
    headerExtra,
    children,
    footer,
  }: {
    headerExtra: ReactNode;
    children: ReactNode;
    footer: ReactNode;
  }) => (
    <>
      {headerExtra}
      {children}
      {footer}
    </>
  ),
}));

const application = 'demo.procurement';
const png =
  'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/aZkAAAAASUVORK5CYII=';
const access = {
  catalog: true,
  print: true,
  savePrint: true,
  publishPrint: true,
  read: true,
  save: true,
  publish: true,
  home: true,
  saveHome: true,
  publishHome: true,
};
let host: HTMLDivElement;
let root: Root;
let client: QueryClient;

function button(name: string) {
  const item = Array.from(host.querySelectorAll('button')).find(
    (node) => node.textContent?.trim() === name,
  );
  if (!item) throw new Error('找不到按钮' + name);
  return item;
}

function input(label: string) {
  const item = host.querySelector<HTMLInputElement>('input[aria-label="' + label + '"]');
  if (!item) throw new Error('找不到输入框' + label);
  return item;
}

async function open(key: string, saved?: PrintDesign, canSave = true) {
  if (saved) client.setQueryData(['printTemplates', application, saved.definition.key], [saved]);
  client.setQueryData(['printTemplates', application], []);
  client.setQueryData(['printSources', application], { sources: [], reports: [] });
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider
          theme={{ zeroRuntime: true, token: { motion: false } }}
          button={{ autoInsertSpace: false }}
        >
          <App>
            <OperationConfirmProvider>
              <PrintTemplates
                key={key}
                application={application}
                access={{ ...access, savePrint: canSave }}
                target={
                  saved && {
                    key: saved.definition.key,
                    publishedVersion: saved.publishedVersion,
                    managed: true,
                  }
                }
                onClose={() => undefined}
              />
            </OperationConfirmProvider>
          </App>
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
  if (!saved) await act(async () => button('新建模板').click());
}

async function select(label: string, file: File) {
  const target = input(label);
  await act(async () => {
    Object.defineProperty(target, 'files', { configurable: true, value: [file] });
    target.dispatchEvent(new Event('change', { bubbles: true }));
  });
}

function pending() {
  let resolve!: (value: string) => void;
  const promise = new Promise<string>((accept) => {
    resolve = accept;
  });
  return { promise, resolve };
}

beforeEach(async () => {
  installJsdomBrowserStubs();
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
  client = new QueryClient({ defaultOptions: { queries: { staleTime: Infinity, retry: false } } });
  await open('first');
});
afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  host.remove();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

it('读图时锁定标题、保存、预览和撤销，完成后图片单独进入历史', async () => {
  const task = pending();
  vi.spyOn(graphics, 'readLogo').mockReturnValue(task.promise);
  const title = input('标题');
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
      title,
      '采购订单',
    );
    title.dispatchEvent(new Event('input', { bubbles: true }));
  });
  expect(button('保存').disabled).toBe(false);
  await select('上传页眉图片', new File([], 'test.png'));
  expect(title.disabled).toBe(true);
  for (const name of ['保存', '校验并预览', '撤销', '关闭'])
    expect(button(name).disabled).toBe(true);
  await act(async () => task.resolve(png));
  expect(title.disabled).toBe(false);
  expect(host.querySelector('img[alt="页眉标识"]')).toBeTruthy();
  await act(async () => button('撤销').click());
  expect(host.querySelector('img[alt="页眉标识"]')).toBeNull();
  expect(title.value).toBe('采购订单');
});

it('取消导入、读图失败和卸载后均不保留旧任务', async () => {
  const text = pending();
  const file = new File([], 'design.json');
  Object.defineProperty(file, 'text', { value: () => text.promise });
  await select('打印模板文件', file);
  expect(input('标题').disabled).toBe(true);
  expect(input('上传页眉图片').disabled).toBe(true);
  await act(async () => button('取消导入').click());
  expect(input('标题').disabled).toBe(false);
  await act(async () =>
    text.resolve(
      JSON.stringify({
        definition: {
          key: application + '.new',
          name: '旧模板',
          sourceKey: application + '.order',
          sourceVersion: 1,
          purpose: 'BILL',
          head: [],
          columns: [],
          children: [],
          title: '手工选择的模板',
          footer: '',
          watermark: '',
          paper: 'A4',
          margin: 10,
          rowHeight: 20,
          fontSize: 10,
        },
      }),
    ),
  );
  expect(input('标题').value).toBe('');
  const invalid = new File([], 'invalid.json');
  Object.defineProperty(invalid, 'text', { value: async () => '{bad' });
  await select('打印模板文件', invalid);
  expect(input('标题').disabled).toBe(false);
  await select('打印模板文件', file);
  expect(input('标题').value).toBe('手工选择的模板');
  const task = pending();
  vi.spyOn(graphics, 'readLogo').mockRejectedValueOnce(new Error()).mockReturnValue(task.promise);
  await select('上传页眉图片', new File([], 'bad.png'));
  expect(input('标题').disabled).toBe(false);
  await select('上传页眉图片', new File([], 'old.png'));
  expect(input('标题').disabled).toBe(true);
  await open('second');
  await act(async () => task.resolve(png));
  expect(input('标题').disabled).toBe(false);
  expect(host.querySelector('img[alt="页眉标识"]')).toBeNull();
});

const released: PrintTemplate = {
  key: application + '.summary',
  name: '费用清单',
  sourceKey: application + '.expense',
  sourceVersion: 1,
  purpose: 'BILL',
  enabled: true,
  preferred: true,
  paper: 'A4',
  landscape: false,
  margin: 12,
  fontSize: 10,
  rowHeight: 24,
  title: '原版',
  footer: '',
  watermark: '',
  repeatHeader: true,
  pagePerBill: true,
  pagePerGroup: false,
  hideEmpty: true,
  subtotal: false,
  head: ['actual'],
  columns: [],
  children: [],
};
const saved: PrintDesign = {
  definition: { ...released, title: '服务器草稿' },
  version: 4,
  publishedVersion: 1,
  changed: true,
  released,
};

it('按键定位受管模板，另行备份服务器草稿，确认载入正式版不执行保存或发布', async () => {
  const compare = vi.spyOn(printApi, 'compare').mockResolvedValue(saved);
  const backup = vi.spyOn(designFile, 'downloadDesignFile').mockImplementation(() => undefined);
  const save = vi
    .spyOn(printApi, 'save')
    .mockResolvedValue({ ...saved, definition: released, version: 5, changed: false });
  const publish = vi.spyOn(printApi, 'publish');
  await open('managed', saved);
  const title = input('标题');
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
      title,
      '浏览器修改',
    );
    title.dispatchEvent(new Event('input', { bubbles: true }));
  });
  await act(async () => button('备份已存草稿').click());
  expect(compare).toHaveBeenCalledWith(application, released.key, expect.any(AbortSignal));
  expect(JSON.parse(backup.mock.calls[0]![0])).toEqual({
    version: 0,
    definition: saved.definition,
  });
  await act(async () => button('核对已发布版本').click());
  expect(host.textContent).toContain('服务器草稿');
  expect(host.textContent).toContain('原版');
  expect(title.value).toBe('浏览器修改');
  await act(async () => button('恢复已发布版本').click());
  const confirm = Array.from(document.querySelectorAll('button')).find(
    (node) => node.textContent === '载入正式版',
  );
  expect(document.body.textContent).toContain('将替换当前未保存的编辑');
  await act(async () => confirm!.click());
  expect(title.value).toBe('原版');
  expect(save).not.toHaveBeenCalled();
  await act(async () => button('保存').click());
  expect(save).toHaveBeenCalledWith({ version: 4, definition: released, restoreVersion: 1 });
  expect(publish).not.toHaveBeenCalled();
  expect(host.textContent).not.toContain('核对已发布版本');
});

it('并发修改后拒绝备份和恢复，只有查看权限时不提供恢复或发布', async () => {
  const compare = vi.spyOn(printApi, 'compare').mockResolvedValue({ ...saved, version: 5 });
  const backup = vi.spyOn(designFile, 'downloadDesignFile').mockImplementation(() => undefined);
  await open('changed', saved);
  await act(async () => button('核对已发布版本').click());
  await act(async () => button('备份已存草稿').click());
  expect(backup).not.toHaveBeenCalled();
  expect(host.textContent).not.toContain('恢复已发布版本');
  compare.mockResolvedValue(saved);
  await open('readonly', saved, false);
  await act(async () => button('核对已发布版本').click());
  expect(host.textContent).toContain('本地正式版');
  expect(host.textContent).not.toContain('恢复已发布版本');
  expect(
    Array.from(host.querySelectorAll('button')).some(
      (node) => node.textContent === '发布' || node.textContent === '保存',
    ),
  ).toBe(false);
});
