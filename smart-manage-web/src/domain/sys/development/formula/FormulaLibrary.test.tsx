// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { App, ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { OperationConfirmProvider } from '@/domain/common/component/OperationConfirmProvider';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { appWorkspaceApi } from '../appWorkspace/api';
import FormulaLibrary from './FormulaLibrary';
import { formulaKeys } from './useFunctions';
import { versionSignature, type FormulaVersion } from './types';
import FunctionPicker from './FunctionPicker';

const saved: FormulaVersion = {
  id: '42',
  version: 2,
  number: 'fee',
  revision: 1,
  released: true,
  definition: {
    key: 'custom.fee.v1',
    digest: 'fixture',
    name: '费用总计',
    parameters: [{ key: 'amount', name: '金额', type: 'DECIMAL' }],
    returnType: 'DECIMAL',
    expression: 'multiplyRound.v1(amount, 0.95, 2)',
    dependencies: [],
  },
  tests: [{ arguments: ['100'], expected: '95.00' }],
};
let root: Root;
let host: HTMLDivElement;
let client: QueryClient;
beforeEach(() => {
  installJsdomBrowserStubs();
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  client.setQueryData(formulaKeys.catalog, [versionSignature(saved.definition)]);
  client.setQueryData(formulaKeys.versions, [saved]);
  vi.spyOn(appWorkspaceApi, 'formulas').mockResolvedValue([saved]);
});
afterEach(async () => {
  await act(async () => root.unmount());
  host.remove();
  client.clear();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});
async function render(editable: boolean) {
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider
          theme={{ zeroRuntime: true, token: { motion: false } }}
          button={{ autoInsertSpace: false }}
        >
          <App>
            <OperationConfirmProvider>
              <FormulaLibrary
                active
                toolbarContext={null}
                access={{ visible: true, save: editable, publish: editable, simulate: editable }}
              />
            </OperationConfirmProvider>
          </App>
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
}
async function click(label: string) {
  const scope = document.querySelector('[role=dialog]') ?? host;
  const target = [...scope.querySelectorAll('button')].find(
    (button) => button.textContent?.trim() === label,
  );
  expect(target, label).toBeDefined();
  await act(async () => target?.click());
}
it('参数插入替换原选区，继续输入从替换后的光标位置开始', async () => {
  await render(true);
  await click('创建新版');
  const input = document.querySelector<HTMLTextAreaElement>('textarea[aria-label="表达式"]')!;
  const start = input.value.indexOf('0.95');
  await act(async () => {
    input.focus();
    input.setSelectionRange(start, start + 4);
  });
  await click('amount');
  expect(input.value).toBe('multiplyRound.v1(amount, amount, 2)');
  expect(document.activeElement).toBe(input);
  expect([input.selectionStart, input.selectionEnd]).toEqual([start + 6, start + 6]);
});

it('创建新版保留参数和用例，使用未保存的表达式试算，另存独立草稿', async () => {
  const simulate = vi
    .spyOn(appWorkspaceApi, 'simulateFormula')
    .mockResolvedValue([{ actual: '95.00', matches: true }]);
  const save = vi
    .spyOn(appWorkspaceApi, 'saveFormula')
    .mockResolvedValue({ ...saved, id: '44', version: 0, revision: 2, released: false });
  await render(true);
  await click('创建新版');
  expect(document.querySelector('[role=dialog]')?.textContent).toContain('第 2 版');
  await click('试算');
  await vi.waitFor(() =>
    expect(document.querySelector('[role=dialog]')?.textContent).toContain('符合'),
  );
  expect(simulate.mock.calls[0]?.[0]).toMatchObject({
    draft: {
      id: undefined,
      version: undefined,
      revision: 2,
      tests: saved.tests,
    },
  });
  await click('保存草稿');
  await vi.waitFor(() => expect(save).toHaveBeenCalled());
  expect(save.mock.calls[0]?.[0]).toMatchObject({
    id: undefined,
    number: 'fee',
    revision: 2,
    expression: saved.definition.expression,
  });
});
it('清空数值期望值后恢复仅试算模式', async () => {
  const simulate = vi
    .spyOn(appWorkspaceApi, 'simulateFormula')
    .mockResolvedValue([{ actual: '95.00', matches: null }]);
  await render(true);
  await click('创建新版');
  const expected = [...document.querySelectorAll<HTMLInputElement>('[role=dialog] input')].find(
    (input) => input.value === '95.00',
  );
  expect(expected).toBeDefined();
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(expected, '');
    expected!.dispatchEvent(new Event('input', { bubbles: true }));
  });
  await click('试算');
  await vi.waitFor(() => expect(simulate).toHaveBeenCalled());
  expect(simulate.mock.calls[0]?.[0]).toMatchObject({
    draft: { tests: [{ arguments: ['100'], expected: undefined }] },
  });
});

it('文本期望值可以明确比较空文本，也可以取消比较', async () => {
  const textVersion: FormulaVersion = {
    ...saved,
    definition: { ...saved.definition, returnType: 'TEXT', expression: "'ok'" },
    tests: [{ arguments: ['100'] }],
  };
  client.setQueryData(formulaKeys.versions, [textVersion]);
  vi.mocked(appWorkspaceApi.formulas).mockResolvedValue([textVersion]);
  const simulate = vi
    .spyOn(appWorkspaceApi, 'simulateFormula')
    .mockResolvedValue([{ actual: 'ok', matches: false }]);
  await render(true);
  await click('创建新版');
  await click('比较空文本');
  await click('试算');
  await vi.waitFor(() => expect(simulate).toHaveBeenCalledTimes(1));
  expect(simulate.mock.calls[0]?.[0]).toMatchObject({ draft: { tests: [{ expected: '' }] } });
  await click('取消比较');
  await click('试算');
  await vi.waitFor(() => expect(simulate).toHaveBeenCalledTimes(2));
  expect(simulate.mock.calls[1]?.[0]).toMatchObject({
    draft: { tests: [{ expected: undefined }] },
  });
});

it('只读访问不展示保存、发布或试算命令', async () => {
  await render(false);
  await click('custom.fee.v1');
  expect(document.querySelector('[role=dialog] textarea')?.hasAttribute('disabled')).toBe(true);
  expect([...document.querySelectorAll('button')].map((button) => button.textContent)).not.toEqual(
    expect.arrayContaining(['试算']),
  );
  expect(host.textContent).not.toContain('创建新版');
});
it('同名本地函数与已冻结版本分别显示，打开时不切换函数', async () => {
  const onChange = vi.fn();
  await act(async () =>
    root.render(
      <FunctionPicker
        functions={[versionSignature({ ...saved.definition, digest: 'other', name: '本地金额' })]}
        value={saved.definition.key}
        snapshot={saved.definition}
        onChange={onChange}
      />,
    ),
  );
  expect(host.textContent).toContain('费用总计');
  expect(host.textContent).toContain('冻结版本');
  expect(onChange).not.toHaveBeenCalled();
});
