// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { beforeEach, afterEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import ConditionEditor from './ConditionEditor';
import type { Condition } from './types';

const condition: Condition = {
  logic: 'AND',
  rules: [{ field: 'days', operator: 'GT', value: '3' }],
};
const fields = [{ label: '请假天数', value: 'days', type: 'NUMBER' as const }];
let root: Root;
let host: HTMLDivElement;
beforeEach(() => {
  installJsdomBrowserStubs();
  host = document.createElement('div');
  root = createRoot(host);
});
afterEach(() => {
  act(() => root.unmount());
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});
function button(label: string) {
  return [...document.body.querySelectorAll('button')].find((item) => item.textContent === label)!;
}
function render(branch?: (label: string, condition?: Condition) => void) {
  act(() =>
    root.render(
      <ConfigProvider
        theme={{ zeroRuntime: true, token: { motion: false } }}
        button={{ autoInsertSpace: false }}
      >
        <ConditionEditor
          value={condition}
          label="超过三天"
          fields={fields}
          onBranchChange={branch}
        />
      </ConfigProvider>,
    ),
  );
  return host.querySelector('input')!;
}
it('连线以名称显示，取消不改变当前条件，确认时名称和规则共同提交', () => {
  const change = vi.fn();
  const ref = render(change);
  expect(ref.value).toBe('超过三天');
  act(() => ref.click());
  expect(document.body.textContent).toContain('连线流转条件');
  act(() => button('取消').click());
  expect(change).not.toHaveBeenCalled();
  act(() => host.querySelector<HTMLElement>('.anticon-search')!.click());
  const name = document.body.querySelector<HTMLInputElement>('input[aria-label="显示文字"]')!;
  expect(name.value).toBe('超过三天');
  act(() => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
      name,
      '  长假  ',
    );
    name.dispatchEvent(new Event('input', { bubbles: true }));
  });
  act(() => button('确定').click());
  expect(change).toHaveBeenCalledWith('长假', condition);
});
it('启动条件展示可读表达式，不要求填写连线名称', () => {
  const ref = render();
  expect(ref.value).toContain('请假天数');
  act(() => {
    ref.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
  });
  expect(document.body.textContent).toContain('条件预览');
  expect(document.body.querySelector('input[aria-label="显示文字"]')).toBeNull();
});
