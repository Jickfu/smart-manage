// @vitest-environment jsdom
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { act, type ComponentProps } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import ListColumnFilter from './ListColumnFilter';
import ListExpandedFilters from './ListExpandedFilters';
import type { ListFilterCondition } from './listQuery';

let container: HTMLDivElement;
let root: Root;

beforeEach(() => {
  installJsdomBrowserStubs();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
});

afterEach(async () => {
  await act(async () => root.unmount());
  container.remove();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

async function renderFilter(props: ComponentProps<typeof ListColumnFilter>) {
  await act(async () => root.render(<ListColumnFilter {...props} />));
}

async function clickOperator(label: string) {
  const button = [...container.querySelectorAll('button')].find(
    (candidate) => candidate.textContent?.replace('✓', '') === label,
  );
  expect(button).toBeTruthy();
  await act(async () => button!.click());
}

async function enterValue(value: string) {
  const input = container.querySelector('input')!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, value);
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
  return input;
}

it('表头布尔筛选未提供选项时可选是和否，保留布尔原值', async () => {
  const onConfirm = vi.fn();
  await renderFilter({ type: 'boolean', field: 'enabled', onConfirm });
  const labels = [...container.querySelectorAll('label')];
  expect(labels.map((item) => item.textContent)).toEqual(['全选', '是', '否']);
  await act(async () => labels[2]!.querySelector('input')!.click());
  await act(async () =>
    [...container.querySelectorAll('button')]
      .find((button) => button.textContent?.replace(/\s/g, '') === '确定')!
      .click(),
  );
  expect(onConfirm).toHaveBeenCalledWith({
    field: 'enabled',
    type: 'boolean',
    operator: 'IN',
    values: [false],
  });
});

describe('列表表头输入型筛选', () => {
  it('字符串可默认精确匹配，表头仍允许切换到包含', async () => {
    await renderFilter({ field: 'uid', type: 'string', defaultOperator: 'EQ', onConfirm: vi.fn() });
    const active = () =>
      container.querySelector('.sm-list-column-filter-operator-active')?.textContent;
    expect(active()).toContain('等于');
    await clickOperator('包含');
    expect(active()).toContain('包含');
  });

  it.each([
    { type: 'string' as const, nextLabel: '等于', value: '销售' },
    { type: 'number' as const, nextLabel: '大于', value: '120.5' },
  ])('$type 切换操作符时保留输入值', async ({ type, nextLabel, value }) => {
    const onConfirm = vi.fn();
    await renderFilter({ field: 'field', type, onConfirm });
    const input = await enterValue(value);
    await clickOperator(nextLabel);
    expect(container.querySelector<HTMLInputElement>('.sm-list-column-filter-value input')).toBe(
      input,
    );
    expect(input.value).toBe(value);
    await act(async () =>
      [...container.querySelectorAll('button')]
        .find((candidate) => candidate.textContent?.replace(/\s/g, '') === '确定')!
        .click(),
    );
    expect(onConfirm).toHaveBeenCalledWith({
      field: 'field',
      type,
      operator: type === 'string' ? 'EQ' : 'GT',
      value,
    });
  });

  it('字符串切到无值操作符再切回时保留原输入', async () => {
    await renderFilter({ field: 'name', type: 'string', onConfirm: vi.fn() });
    await enterValue('采购');
    await clickOperator('为空');
    expect(container.querySelector('.sm-list-column-filter-value')).toBeNull();
    await clickOperator('不等于');
    expect(
      container.querySelector<HTMLInputElement>('.sm-list-column-filter-value input')?.value,
    ).toBe('采购');
  });

  it('日期切换到其他操作符再切回时保留当前日期草稿', async () => {
    await renderFilter({
      field: 'createdTime',
      type: 'date',
      value: {
        field: 'createdTime',
        type: 'date',
        operator: 'EQ',
        value: '2026-09-15',
      },
      onConfirm: vi.fn(),
    });
    expect(
      container.querySelector<HTMLInputElement>('.sm-list-column-filter-value input')?.value,
    ).toBe('2026-09-15');
    await clickOperator('今天');
    expect(container.querySelector('.sm-list-column-filter-value')).toBeNull();
    await clickOperator('等于');
    expect(
      container.querySelector<HTMLInputElement>('.sm-list-column-filter-value input')?.value,
    ).toBe('2026-09-15');
  });

  it('日期时间按北京时间显示整秒，切换操作符后保持跨日范围', async () => {
    await renderFilter({
      field: 'repairTime',
      type: 'datetime',
      value: {
        field: 'repairTime',
        type: 'datetime',
        operator: 'BETWEEN',
        values: ['2031-01-01T12:30', '2031-01-02 00:00:01'],
      },
      onConfirm: vi.fn(),
    });
    await clickOperator('等于');
    await clickOperator('从…到…');
    expect(
      [...container.querySelectorAll<HTMLInputElement>('.sm-list-column-filter-value input')].map(
        (input) => input.value,
      ),
    ).toEqual(['2031-01-01 12:30:00', '2031-01-02 00:00:01']);
  });

  it('日期时间区间兼容按自然日保存的起止值', async () => {
    await renderFilter({
      field: 'repairTime',
      type: 'datetime',
      value: {
        field: 'repairTime',
        type: 'datetime',
        operator: 'BETWEEN',
        values: ['2031-02-01', '2031-02-28'],
      },
      onConfirm: vi.fn(),
    });
    expect(
      [...container.querySelectorAll<HTMLInputElement>('.sm-list-column-filter-value input')].map(
        (input) => input.value,
      ),
    ).toEqual(['2031-02-01 00:00:00', '2031-02-28 23:59:59']);
  });

  it('日期区间切换到等于再切回时保留区间草稿', async () => {
    await renderFilter({
      field: 'createdTime',
      type: 'date',
      value: {
        field: 'createdTime',
        type: 'date',
        operator: 'BETWEEN',
        values: ['2026-09-01', '2026-09-27'],
      },
      onConfirm: vi.fn(),
    });
    await clickOperator('从…到…');
    expect(
      [...container.querySelectorAll<HTMLInputElement>('.sm-list-column-filter-value input')].map(
        (input) => input.value,
      ),
    ).toEqual(['2026-09-01', '2026-09-27']);
    await clickOperator('等于');
    await clickOperator('从…到…');
    expect(
      [...container.querySelectorAll<HTMLInputElement>('.sm-list-column-filter-value input')].map(
        (input) => input.value,
      ),
    ).toEqual(['2026-09-01', '2026-09-27']);
  });
});

it.each<{
  numeric?: boolean;
  applied?: Omit<ListFilterCondition, 'field'>;
  defaultOperator?: 'EQ' | 'CONTAINS';
  expected: string;
}>([
  { expected: 'CONTAINS' },
  { defaultOperator: 'EQ', expected: 'EQ' },
  { applied: { type: 'string', operator: 'EQ', value: '1' }, expected: 'EQ' },
  { applied: { type: 'string', operator: 'STARTS_WITH', value: '1' }, expected: 'STARTS_WITH' },
  { applied: { type: 'string', operator: 'EMPTY' }, expected: 'CONTAINS' },
  { applied: { type: 'string', operator: 'BETWEEN', values: ['1', '2'] }, expected: 'CONTAINS' },
  { applied: { type: 'number', operator: 'GT', value: 1 }, expected: 'CONTAINS' },
  { numeric: true, applied: { type: 'number', operator: 'GT', value: 1 }, expected: 'GT' },
])(
  '展开区编辑 $applied 时按 $expected 匹配',
  async ({ numeric, applied, defaultOperator, expected }) => {
    const onChange = vi.fn();
    await act(async () =>
      root.render(
        <ListExpandedFilters
          features={{
            uid: {
              label: '用户编号',
              filter: numeric ? { type: 'number' } : { type: 'string', defaultOperator },
            },
          }}
          fields={['uid']}
          filters={applied ? [{ field: 'uid', ...applied }] : []}
          onChange={onChange}
        />,
      ),
    );
    await act(async () => {
      container
        .querySelector('input')!
        .dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
    });
    expect(onChange).not.toHaveBeenCalled();
    const input = await enterValue('00123');
    await act(async () => {
      input.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
    });
    expect(onChange).toHaveBeenCalledWith([
      { field: 'uid', type: numeric ? 'number' : 'string', operator: expected, value: '00123' },
    ]);
  },
);
