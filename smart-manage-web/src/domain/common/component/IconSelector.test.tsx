// @vitest-environment jsdom
import { ConfigProvider } from 'antd';
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import IconSelector from './IconSelector';

// 只替换启动时加载的图标目录，保留真实触发器、弹框和键盘事件。
vi.mock('./iconResolver', () => ({
  selectableIconNames: ['HomeOutlined', 'UserOutlined'],
  resolveIcon: () => null,
}));

let root: Root;
let container: HTMLDivElement;
const onChange = vi.fn();

beforeEach(() => {
  installJsdomBrowserStubs();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  onChange.mockReset();
});

afterEach(async () => {
  await act(async () => root.unmount());
  container.remove();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

async function renderSelector(disabled = false, formDisabled = false) {
  await act(async () =>
    root.render(
      <ConfigProvider
        componentDisabled={formDisabled}
        theme={{ zeroRuntime: true, token: { motion: false } }}
      >
        <IconSelector value="HomeOutlined" onChange={onChange} disabled={disabled} />
      </ConfigProvider>,
    ),
  );
}

function trigger() {
  return container.querySelector<HTMLElement>('.sm-icon-selector-trigger')!;
}

it.each([true, false])(
  '冻结后撤销已打开的图标选择，恢复时不重放暂存值（字段禁用=%s）',
  async (fieldDisabled) => {
    await renderSelector();
    await act(async () => trigger().click());
    await act(async () =>
      document.querySelector<HTMLButtonElement>('[title="UserOutlined"]')!.click(),
    );
    await renderSelector(fieldDisabled, !fieldDisabled);
    expect(document.querySelector('[role="dialog"]')).toBeNull();
    await act(async () => trigger().click());
    await renderSelector();
    expect(document.querySelector('[role="dialog"]')).toBeNull();
    expect(onChange).not.toHaveBeenCalled();
    await act(async () => trigger().click());
    expect(document.querySelector('[title="HomeOutlined"]')?.getAttribute('aria-pressed')).toBe(
      'true',
    );
    await act(async () =>
      document
        .querySelector('[title="UserOutlined"]')!
        .dispatchEvent(new MouseEvent('dblclick', { bubbles: true })),
    );
    expect(onChange).toHaveBeenCalledExactlyOnceWith('UserOutlined');
  },
);

it('键盘激活清空按钮不会同时打开选择弹框', async () => {
  await renderSelector();
  const clear = container.querySelector<HTMLButtonElement>('[aria-label="清空图标"]')!;
  clear.focus();
  await act(async () => {
    // jsdom 不会为按键合成原生 click，只有未取消默认行为时才补发。
    const event = new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true });
    if (clear.dispatchEvent(event)) clear.click();
  });
  expect(document.querySelector('[role="dialog"]')).toBeNull();
  expect(onChange).toHaveBeenCalledExactlyOnceWith(undefined);
});
