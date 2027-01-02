// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { beforeEach, afterEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import ConditionEditor from './ConditionEditor';
import { availableFields, type FieldChoice } from './model';
import type { BusinessFields, Condition } from './types';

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
function render(
  branch?: (label: string, condition?: Condition) => void,
  value = condition,
  choices: FieldChoice[] = fields,
) {
  act(() =>
    root.render(
      <ConfigProvider
        theme={{ zeroRuntime: true, token: { motion: false } }}
        button={{ autoInsertSpace: false }}
      >
        <ConditionEditor value={value} label="超过三天" fields={choices} onBranchChange={branch} />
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
const business: BusinessFields = {
  key: 'repair',
  conditionFields: { priority: 'TEXT', bizDate: 'TEXT', equipment: 'TEXT' },
  conditionLabels: { priority: '紧急程度', bizDate: '业务日期', equipment: '设备' },
  fieldHints: {
    priority: {
      kind: 'ENUM',
      options: [
        { value: 'URGENT', label: '紧急', disabled: false },
        { value: 'OLD', label: '旧等级', disabled: true },
      ],
    },
    bizDate: { kind: 'DATE', options: [] },
    equipment: { kind: 'REFERENCE', options: [] },
  },
};
it('连线常量选枚举和日期后预览名称，提交编码及自然日，引用只提示本地 ID 风险', async () => {
  const change = vi.fn();
  const input = render(
    change,
    {
      logic: 'AND',
      rules: [
        { field: 'priority', operator: 'EQ', value: 'OLD' },
        { field: 'bizDate', operator: 'NE', value: '2026-01-01' },
        { field: 'equipment', operator: 'EQ', value: '135' },
      ],
    },
    availableFields(business),
  );
  expect(input.title).toContain('旧等级（已停用）');
  act(() => input.click());
  expect(
    document.body.querySelector('[aria-label*="无法随应用方案交付，建议改用字段比较"]'),
  ).not.toBeNull();
  const select = document.querySelector<HTMLInputElement>('input[aria-label="条件常量"]')!;
  await act(async () => {
    select.dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
  });
  await act(async () => document.querySelector<HTMLElement>('[title="紧急"]')!.click());
  const date = document.querySelector<HTMLInputElement>('input[placeholder="选择日期"]')!;
  await act(async () => date.click());
  await act(async () => document.querySelector<HTMLElement>('td[title="2026-01-02"]')!.click());
  expect(document.body.textContent).toContain('单据 · 紧急程度 等于 “紧急”');
  act(() => button('确定').click());
  expect(change).toHaveBeenCalledWith('超过三天', {
    logic: 'AND',
    rules: [
      { field: 'priority', operator: 'EQ', value: 'URGENT' },
      { field: 'bizDate', operator: 'NE', value: '2026-01-02' },
      { field: 'equipment', operator: 'EQ', value: '135' },
    ],
  });
});
it('审批条件保留维修报修日期时间的完整秒数', () => {
  const change = vi.fn();
  const condition: Condition = {
    logic: 'AND',
    rules: [{ field: 'reportedAt', operator: 'EQ', value: '2030-05-01 23:59:59' }],
  };
  const input = render(
    change,
    condition,
    availableFields({
      ...business,
      conditionFields: { reportedAt: 'TEXT' },
      conditionLabels: { reportedAt: '报修时间' },
      fieldHints: { reportedAt: { kind: 'DATETIME', options: [] } },
    }),
  );
  act(() => input.click());
  expect(document.querySelector<HTMLInputElement>('input[placeholder="选择日期时间"]')?.value).toBe(
    '2030-05-01 23:59:59',
  );
  const name = document.querySelector<HTMLInputElement>('input[aria-label="显示文字"]')!;
  act(() => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
      name,
      '夜间报修',
    );
    name.dispatchEvent(new Event('input', { bubbles: true }));
  });
  act(() => button('确定').click());
  expect(change).toHaveBeenCalledWith('夜间报修', condition);
});

it('历史枚举编码和非标准日期按原值显示，继续编辑时不静默改写', () => {
  const original: Condition = {
    logic: 'AND',
    rules: [
      { field: 'priority', operator: 'NE', value: 'REMOVED' },
      { field: 'bizDate', operator: 'EQ', value: '2026/3/2' },
    ],
  };
  const change = vi.fn();
  const input = render(change, original, availableFields(business));
  act(() => input.click());
  expect(document.body.textContent).toContain('REMOVED（未匹配）');
  expect(document.querySelector<HTMLInputElement>('input[value="2026/3/2"]')).not.toBeNull();
  const name = document.querySelector<HTMLInputElement>('input[aria-label="显示文字"]')!;
  act(() => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(name, '旧流程');
    name.dispatchEvent(new Event('input', { bubbles: true }));
  });
  act(() => button('确定').click());
  expect(change).toHaveBeenCalledWith('旧流程', original);
});
