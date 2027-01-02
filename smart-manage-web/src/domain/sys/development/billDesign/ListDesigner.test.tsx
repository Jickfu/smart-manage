// @vitest-environment jsdom
import { act, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { App, ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import {
  listSources,
  listFeatures,
  listUsesField,
  listViewOf,
  readableListView,
  withListView,
} from '../billRuntime/listModel';
import { listRowKey, previewRows } from '../billRuntime/listPreview';
import { sample } from '../billRuntime/billSample';
import type { BillDefinition } from '../billRuntime/types';
import { edit, openDraft, step } from './history';
import {
  addListField,
  addListFields,
  changeRegion,
  listOutline,
  reorderRegion,
  trail,
  usesPropertyFilters,
} from './listDesignModel';
import ListDesigner from './ListDesigner';
import { deleteUnbound } from './model';

const definition: BillDefinition = {
  objectKey: 'demo.office.request',
  name: '出差申请',
  entities: [
    {
      id: 'header',
      key: 'head',
      name: '单据头',
      fields: [
        { id: 'subject', name: '出差事由', key: 'subject', type: 'TEXT' },
        { id: 'applicant', name: '申请人', key: 'applicant', type: 'USER' },
        {
          id: 'type',
          name: '出差类型',
          key: 'type',
          type: 'ENUM',
          options: [{ value: 'A', label: '国内' }],
        },
        {
          id: 'guests',
          name: '同行人员',
          key: 'guests',
          type: 'MULTI_REFERENCE',
          target: 'USER',
          rules: { display: 'both' },
        },
      ],
    },
    {
      id: 'entry',
      key: 'cost',
      name: '预计费用',
      fields: [
        { id: 'money', name: '金额', key: 'amount', type: 'DECIMAL' },
        { id: 'desc', name: '费用说明', key: 'description', type: 'TEXT' },
      ],
    },
  ],
  listFields: ['subject'],
  operations: ['save'],
  plugins: [],
  layout: { id: 'root', type: 'Flex' },
};
const sources = listSources(definition);
const view = listViewOf(definition);
const snapshot = sample(definition, '2026-12-28');
afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

it('实体取自完整单头和分录，引用展开公开属性，枚举只占一个字段，大纲只列已放置元素', () => {
  expect([...sources.keys()]).toEqual([
    'sys:number',
    'sys:bizDate',
    'sys:billStatus',
    'subject',
    'applicant',
    'applicant.number',
    'applicant.name',
    'type',
    'guests',
    'guests.number',
    'guests.name',
    'money',
    'desc',
  ]);
  const result = addListField(view, sources.get('applicant.number')!, 'table');
  if (typeof result === 'string' || !result.next) throw new Error('未添加引用属性');
  const changed = withListView(definition, result.next);
  expect(listUsesField(changed, 'applicant')).toBe(true);
  expect(listUsesField(changed, 'money')).toBe(false);
  expect(changed.listFields).toEqual(['subject']);
  expect(readableListView(result.next, changed)).toBe(true);
  expect(readableListView({ ...result.next, common: ['applicant.private'] }, changed)).toBe(false);
  expect(addListField(result.next, sources.get('applicant.number')!, 'table')).toEqual({
    selected: result.selected,
  });
  expect(
    trail(listOutline(changed, result.next, sources), result.selected).map((item) => item.title),
  ).toEqual(['出差申请列表', '表格', '申请人编码']);
  expect(changeRegion(result.next, result.selected, 0)?.columns).toEqual(view.columns);
  expect(definition.listView).toBeUndefined();
});

it('预览汇总保持精度，原始分录同一行和分开命中语义不同，明细展开有独立行键', () => {
  const record = {
    ...snapshot,
    entries: {
      cost: [
        { id: '11', values: { description: '火车', amount: '99999999999999.99' } },
        { id: '12', values: { description: '飞机', amount: '0.02' } },
      ],
    },
  };
  const projection = {
    ...view,
    columns: [...view.columns, { id: 'sum', path: 'money', aggregate: 'SUM' as const }],
  };
  const fixedFilters = [
    { path: 'desc', operator: 'EQ', values: ['飞机'] },
    { path: 'money', operator: 'GT', values: ['1'] },
  ];
  const run = (current: typeof view, detail?: string) =>
    previewRows(record, current, sources, detail, '', [], undefined);
  expect(run(projection)[0]?.entries.cost?.[0]?.values.amount).toBe('100000000000000.01');
  expect(run({ ...projection, fixedFilters })).toHaveLength(0);
  expect(run({ ...projection, fixedFilters, separateRows: true })).toHaveLength(1);
  const details = run({ ...projection, detailId: 'entry' }, 'cost');
  expect(details.map((row) => listRowKey(row, 'cost'))).toEqual(['preview:11', 'preview:12']);
  expect(details[0]?.entries.cost?.[0]?.values.amount).toBe('99999999999999.99');
  expect(record.entries.cost).toHaveLength(2);
});

it('仅作为分页来源的分录也必须先解除依赖才能删除', () => {
  expect(
    deleteUnbound({ ...definition, listView: { ...view, detailId: 'entry' } }, 'entry'),
  ).toContain('分页');
  expect(typeof deleteUnbound(definition, 'entry')).toBe('object');
});

async function mountDesigner(initial: BillDefinition) {
  installJsdomBrowserStubs();
  const host = document.createElement('div');
  document.body.append(host);
  const root = createRoot(host);
  const client = new QueryClient();

  let editor = openDraft({ definition: initial });
  function Scene() {
    const [model, setModel] = useState(initial);
    return (
      <ListDesigner
        definition={model}
        catalog={{ plugins: [], apps: [] }}
        onChange={(next) => {
          editor = edit(editor, { definition: next, selected: editor.selected });
          setModel(next);
        }}
        onSettings={vi.fn()}
      />
    );
  }
  await act(async () =>
    root.render(
      <ConfigProvider
        theme={{ zeroRuntime: true, token: { motion: false } }}
        button={{ autoInsertSpace: false }}
      >
        <QueryClientProvider client={client}>
          <App>
            <Scene />
          </App>
        </QueryClientProvider>
      </ConfigProvider>,
    ),
  );

  const button = (name: string) =>
    Array.from(host.querySelectorAll('button')).find((item) => item.textContent === name)!;
  const search = async (value: string) =>
    act(async () => {
      const input = host.querySelector<HTMLInputElement>('.sm-bd-search input')!;
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, value);
      input.dispatchEvent(new Event('input', { bubbles: true }));
    });
  return {
    host,
    button,
    search,
    current: () => editor,
    dispose: () => {
      act(() => root.unmount());
      host.remove();
      client.clear();
    },
  };
}

it('在真实列表设计器点击未上屏字段添加列，复用列表框架，移除后字段仍可用且不保存个人设置', async () => {
  const write = vi.spyOn(Storage.prototype, 'setItem');
  const initial = structuredClone(definition);
  initial.entities[0]!.fields.push({
    id: 'project',
    name: '关联项目',
    key: 'projectId',
    type: 'REFERENCE',
    target: 'BILL',
    objectRef: {
      objectKey: 'demo.office.project',
      version: 1,
      properties: [{ id: 'field:budget', name: '预算', type: 'DECIMAL' }],
    },
  });

  initial.listView = {
    ...view,
    columns: [...view.columns, { path: 'guests', id: 'people', format: 'tags' }],
  };
  const { host, button, search, current, dispose } = await mountDesigner(initial);
  try {
    const original = host.querySelector<HTMLElement>('.sm-bd-list-source[title^="出差类型"]');
    expect(original).not.toBeNull();
    await act(async () => original!.click());
    expect(current().definition.listView?.columns.at(-1)?.path).toBe('type');
    expect(host.querySelector('.sm-list-page')?.textContent).toContain('国内');
    expect(host.querySelector('.sm-list-page')?.textContent).toContain('001 · 示例同行人员');
    expect(host.querySelector('[aria-label="列设置"]')).toBeNull();
    await act(async () => button('移除').click());
    expect(current().definition.listView?.columns.some((column) => column.path === 'type')).toBe(
      false,
    );
    expect(host.querySelector('.sm-bd-list-source[title^="出差类型"]')).not.toBeNull();
    await search('预算');
    const property = host.querySelector<HTMLElement>(
      '.sm-bd-list-source[title^="关联项目 · 预算"]',
    );
    expect(property?.textContent).toContain('小数');
    await act(async () => property!.click());
    expect(current().definition.listView?.columns.at(-1)?.path).toBe('project.field:budget');
    expect(host.querySelector('.sm-list-page')?.textContent).toContain('关联项目 · 预算');
    expect(write).not.toHaveBeenCalled();
  } finally {
    dispose();
  }
});

it('批量添加跨搜索保留勾选，按树序加入独立的引用属性与分录，整组仅产生一次撤销', async () => {
  const { host, button, search, current, dispose } = await mountDesigner(definition);
  const clickSource = async (title: string) =>
    act(async () => {
      host.querySelector<HTMLElement>('.sm-bd-list-source[title^="' + title + ' ·"]')!.click();
    });
  try {
    await act(async () => button('批量添加').click());
    await clickSource('出差事由');
    expect(button('添加所选（0）').disabled).toBe(true);
    await clickSource('预计费用 · 金额');
    await search('编码');
    await clickSource('申请人编码');
    expect(current().past).toHaveLength(0);
    await act(async () => button('添加所选（2）').click());
    expect(
      current()
        .definition.listView?.columns.slice(-2)
        .map((column) => column.path),
    ).toEqual(['applicant.number', 'money']);
    expect(current().past).toHaveLength(1);
    expect(step(current(), true).definition).toBe(definition);
    expect(host.querySelector('.sm-bd-property-head')?.textContent).toContain('6 / 6');
    await act(async () => button('前移').click());
    expect(current().definition.listView?.columns.at(-2)?.path).toBe('money');
    expect(host.querySelector('.sm-bd-property-head')?.textContent).toContain('5 / 6');
  } finally {
    dispose();
  }
});

it('勾选实体仅选搜索命中的可用字段，切换投放区域清除原勾选并保留检索', async () => {
  const { host, button, search, current, dispose } = await mountDesigner(definition);
  const selectGroup = async (title: string) =>
    act(async () => {
      const group = Array.from(
        host.querySelectorAll<HTMLElement>('.sm-bd-list-entities [role="treeitem"] span'),
      ).find((item) => item.textContent === title);
      group!.click();
    });
  try {
    await search('编码');
    await act(async () => button('批量添加').click());
    await selectGroup('单据头');
    // 编码本身已在列表中，只会选中两个引用的编码属性。
    expect(button('添加所选（2）').disabled).toBe(false);
    await act(async () => button('快捷搜索').click());
    expect(host.querySelector<HTMLInputElement>('[aria-label="搜索实体字段"]')?.value).toBe('编码');
    expect(button('添加所选（0）').disabled).toBe(true);
    await selectGroup('单据头');
    // 单选申请人的编码可搜索，同行人员的多选编码只供展示。
    expect(button('添加所选（1）').disabled).toBe(false);
    await search('');
    await selectGroup('预计费用');
    await act(async () => button('添加所选（2）').click());
    expect(current().definition.listView?.quick).toEqual([
      'sys:number',
      'applicant.number',
      'desc',
    ]);
    expect(current().definition.listView?.columns).toEqual(view.columns);
    expect(current().past).toHaveLength(1);
  } finally {
    dispose();
  }
});

it('批量查询沿用区域限制，跨区重复、多选属性、非文本和超限均不提交部分变更', () => {
  const fields = (...paths: string[]) => paths.map((path) => sources.get(path)!);
  expect(addListFields(view, fields('subject', 'money'), 'quick')).toContain('文本');
  expect(addListFields(view, fields('money', 'guests.name'), 'common')).toContain('引用字段');
  expect(addListFields(view, fields('money', 'applicant.name'), 'common')).toMatchObject({
    next: { common: ['money', 'applicant.name'] },
  });
  expect(
    addListFields({ ...view, advanced: ['desc'] }, fields('money', 'desc'), 'common'),
  ).toContain('方案查询');
  const full = { ...view, common: Array.from({ length: 99 }, (_, index) => 'field' + index) };
  expect(addListFields(full, fields('money', 'type'), 'common')).toContain('100');
  expect(full.common).toHaveLength(99);
  expect(view.quick).toEqual(['sys:number']);
  expect(view.common).toEqual([]);
});

it('按单选引用的当前属性筛选，数值与日期时间依原类型比较，截止秒包含小数秒', () => {
  const copy = structuredClone(definition);
  copy.entities[0]!.fields.push({
    id: 'leave',
    key: 'leave',
    name: '请假',
    type: 'REFERENCE',
    target: 'BILL',
    objectRef: {
      objectKey: 'demo.office.leave',
      version: 2,
      properties: [
        { id: 'field:endTime', name: '结束时间', type: 'DATETIME' },
        { id: 'field:days', name: '天数', type: 'DECIMAL' },
      ],
    },
  });
  const time = 'leave.field:endTime';
  const days = 'leave.field:days';
  const fields = listSources(copy);
  const record = sample(copy, '2031-02-04');
  record.labels = { ...record.labels, [time]: '2031-02-04T12:10:15.1234', [days]: '10.00' };
  const configured = { ...view, common: [time], advanced: [days], quick: ['leave.number'] };
  expect(usesPropertyFilters({ ...copy, listView: configured })).toBe(true);
  expect(
    usesPropertyFilters({ ...copy, listView: { ...view, columns: [{ id: 'days', path: days }] } }),
  ).toBe(false);
  const features = listFeatures(configured, fields);
  expect(features[time]?.filter?.type).toBe('datetime');
  expect(features[days]?.filter?.type).toBe('number');
  const filter = (end: string) =>
    previewRows(record, configured, fields, undefined, '001', [
      { field: time, type: 'datetime', operator: 'BETWEEN', values: ['2031-02-03 12:00:00', end] },
      { field: days, type: 'number', operator: 'GT', value: '9.99' },
    ]);
  expect(filter('2031-02-04 12:10:15')).toHaveLength(1);
  expect(filter('2031-02-04 12:10:14')).toHaveLength(0);
});

it('大纲可跨多列拖动，保留列属性与默认排序，原位和越区放置均不修改定义', () => {
  const start = {
    ...view,
    sortId: 'number',
    sortOrder: 'ASC' as const,
    common: ['subject', 'money', 'type'],
  };
  const last = reorderRegion(start, 'col:number', 'col:field-subject', false);
  expect(last?.columns.at(-1)).toEqual(view.columns[0]);
  expect(last?.sortId).toBe('number');
  expect(reorderRegion(last!, 'col:number', 'col:bizDate', true)).toEqual(start);
  expect(reorderRegion(start, 'common:type', 'common:subject', true)?.common).toEqual([
    'type',
    'subject',
    'money',
  ]);
  expect(reorderRegion(start, 'common:type', 'common:money', false)).toBeUndefined();
  expect(reorderRegion(start, 'col:number', 'col:number', true)).toBeUndefined();
  expect(reorderRegion(start, 'col:number', 'common:subject', true)).toBeUndefined();
  expect(reorderRegion(start, 'col:number', 'table', true)).toBeUndefined();
});
