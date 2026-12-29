// @vitest-environment jsdom
import { act, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { App, ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import {
  listSources,
  listUsesField,
  listViewOf,
  readableListView,
  withListView,
} from '../billRuntime/listModel';
import { listRowKey, previewRows } from '../billRuntime/listPreview';
import { sample } from '../billRuntime/billSample';
import type { BillDefinition } from '../billRuntime/types';
import { addListField, changeRegion, listOutline, trail } from './listDesignModel';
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

it('在真实列表设计器点击未上屏字段添加列，复用列表框架，移除后字段仍可用且不保存个人设置', async () => {
  installJsdomBrowserStubs();
  const host = document.createElement('div');
  document.body.append(host);
  const root = createRoot(host);
  const client = new QueryClient();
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
  let updated = initial;
  function Scene() {
    const [model, setModel] = useState<BillDefinition>({
      ...initial,
      listView: {
        ...view,
        columns: [...view.columns, { path: 'guests', id: 'people', format: 'tags' }],
      },
    });
    return (
      <ListDesigner
        definition={model}
        catalog={{ plugins: [], apps: [] }}
        onChange={(next) => {
          updated = next;
          setModel(next);
        }}
        onSettings={vi.fn()}
      />
    );
  }
  try {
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
    const original = host.querySelector<HTMLElement>('.sm-bd-list-source[title^="出差类型"]');
    expect(original).not.toBeNull();
    await act(async () => original!.click());
    expect(updated.listView?.columns.at(-1)?.path).toBe('type');
    expect(host.querySelector('.sm-list-page')?.textContent).toContain('国内');
    expect(host.querySelector('.sm-list-page')?.textContent).toContain('001 · 示例同行人员');
    expect(host.querySelector('[aria-label="列设置"]')).toBeNull();
    const remove = Array.from(host.querySelectorAll('button')).find(
      (button) => button.textContent === '移除',
    );
    await act(async () => remove!.click());
    expect(updated.listView?.columns.some((column) => column.path === 'type')).toBe(false);
    expect(host.querySelector('.sm-bd-list-source[title^="出差类型"]')).not.toBeNull();
    await act(async () => {
      const input = host.querySelector<HTMLInputElement>('.sm-bd-search input')!;
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
        input,
        '预算',
      );
      input.dispatchEvent(new Event('input', { bubbles: true }));
    });
    const property = host.querySelector<HTMLElement>(
      '.sm-bd-list-source[title^="关联项目 · 预算"]',
    );
    expect(property?.textContent).toContain('小数');
    await act(async () => property!.click());
    expect(updated.listView?.columns.at(-1)?.path).toBe('project.field:budget');
    expect(host.querySelector('.sm-list-page')?.textContent).toContain('关联项目 · 预算');
    expect(write).not.toHaveBeenCalled();
  } finally {
    act(() => root.unmount());
    host.remove();
    client.clear();
  }
});
