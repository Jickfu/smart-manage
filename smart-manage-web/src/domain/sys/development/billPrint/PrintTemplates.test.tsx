// @vitest-environment jsdom
import { act, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { App, ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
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

async function open(key: string) {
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
                access={access}
                onClose={() => undefined}
              />
            </OperationConfirmProvider>
          </App>
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
  await act(async () => button('新建模板').click());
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
