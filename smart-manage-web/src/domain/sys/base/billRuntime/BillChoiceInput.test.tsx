// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { Form } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import BillChoiceInput from './BillChoiceInput';
import type { BillField } from './types';

const field: BillField = {
  id: 'tags',
  key: 'tags',
  name: '标签',
  type: 'MULTI_ENUM',
  options: [
    { value: 'A', label: '甲', disabled: true },
    { value: 'B', label: '乙', disabled: false },
    { value: 'C', label: '丙' },
  ],
};
let host: HTMLDivElement;
let root: Root;
beforeEach(() => {
  installJsdomBrowserStubs();
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
});
afterEach(async () => {
  await act(async () => root.unmount());
  host.remove();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

async function render(formDisabled: boolean, fieldDisabled: boolean) {
  const changed = vi.fn();
  await act(async () =>
    root.render(
      <Form disabled={formDisabled} initialValues={{ tags: ['A'] }} onValuesChange={changed}>
        <Form.Item name="tags" noStyle>
          <BillChoiceInput field={field} presentation="inline" disabled={fieldDisabled} />
        </Form.Item>
      </Form>,
    ),
  );
  const choice = (value: string) =>
    host.querySelector<HTMLInputElement>('input[value="' + value + '"]')!;
  return { changed, choice };
}

it.each([
  [true, false],
  [false, true],
  [true, true],
])('平铺多选遵守表单禁用 %s 和字段只读 %s', async (formDisabled, fieldDisabled) => {
  const { changed, choice } = await render(formDisabled, fieldDisabled);
  for (const value of ['A', 'B', 'C']) {
    expect(choice(value).disabled).toBe(true);
    await act(async () => choice(value).click());
  }
  expect(changed).not.toHaveBeenCalled();
});

it('可编辑时允许单独移除历史停用值，保留其他选项且不能重新选中停用值', async () => {
  const { changed, choice } = await render(false, false);
  expect(choice('A').checked).toBe(true);
  expect(host.textContent).toContain('甲（已停用）');
  await act(async () => choice('B').click());
  await act(async () => choice('A').click());
  expect(choice('A').disabled).toBe(true);
  expect(choice('A').checked).toBe(false);
  await act(async () => choice('A').click());
  expect(changed.mock.calls.map(([values]) => values.tags)).toEqual([['A', 'B'], ['B']]);
});
