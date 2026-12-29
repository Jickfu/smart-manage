// @vitest-environment jsdom
import { act, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { App, ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { expect, it, onTestFinished, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { billObjectApi } from '../billObject/api';
import { billObjectAccess } from '../billObject/permissions';
import { billObjectKeys } from '../billObject/queryKeys';
import type { BillObjectDetail, BillObjectField, BillObjectSummary } from '../billObject/types';
import type { BillField } from '../billRuntime/types';
import FieldOptions from './FieldOptions';
import { newDefinition } from './model';
import { objectFields } from './referenceModel';

const project: BillObjectSummary = {
  objectKey: 'demo.office.project',
  domain: 'demo',
  domainName: '业务示例',
  app: 'office',
  appName: '办公管理',
  name: '项目',
  version: 2,
  definitionSource: 'METADATA',
  operations: ['REFERENCE'],
};
const title: BillObjectField = {
  id: 'projectTitle',
  key: 'title',
  name: '项目名称',
  type: 'TEXT',
  target: null,
  category: null,
  required: false,
  writable: true,
  defaulted: false,
  referenceProperties: [],
  options: [],
  maxLength: null,
  precision: null,
  scale: null,
};
const detail: BillObjectDetail = {
  ...project,
  fields: [
    title,
    { ...title, id: 'budget', type: 'DECIMAL', key: 'amount', name: '预算' },
    { ...title, id: 'user', type: 'USER', target: 'USER', name: '负责人' },
    { ...title, id: 'flags', type: 'MULTI_ENUM', name: '标签' },
  ],
  entries: [{ id: 'rows', key: 'cost', name: '分录', fields: [title] }],
};

it('业务对象名称与属性只来自单头公开标量，编码与系统项分开', () => {
  const { names, properties } = objectFields(detail);
  expect(names).toEqual([title]);
  expect(properties.map((item) => item.id)).toEqual([
    'bizDate',
    'billStatus',
    'field:projectTitle',
    'field:budget',
  ]);
});

const reference: BillField = {
  id: 'ref',
  key: 'ref',
  name: '项目',
  type: 'REFERENCE',
  target: 'BILL',
  objectRef: {
    objectKey: project.objectKey,
    version: project.version,
    nameFieldId: title.id,
    properties: [{ id: 'field:budget', type: 'DECIMAL', name: '预算' }],
  },
};
const budget: BillField = { id: 'budget', key: 'budget', name: '费用', type: 'DECIMAL' };

async function mount(initial: BillField, installed = false) {
  installJsdomBrowserStubs();
  const host = document.createElement('div');
  document.body.append(host);
  const root = createRoot(host);
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  const definition = newDefinition('demo.office', 'travel', '出差申请', 't_demo_travel');
  const catalog: BillObjectSummary[] = [
    project,
    { ...project, objectKey: definition.objectKey, name: '出差申请' },
    { ...project, objectKey: 'demo.office.leave', name: '请假单', operations: ['READ'] },
  ];
  client.setQueryData(['current-user-permissions', billObjectAccess.prefix], ['*']);
  client.setQueryData(billObjectKeys.lists(), catalog);
  client.setQueryData(billObjectKeys.detail(project.objectKey, project.version), detail);
  vi.spyOn(billObjectApi, 'list').mockResolvedValue(catalog);
  onTestFinished(() => {
    act(() => root.unmount());
    host.remove();
    client.clear();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });
  let updated = initial;
  function Scene() {
    const [field, setField] = useState(initial);
    const owner = {
      ...definition.entities[0]!,
      fields: field.id === 'ref' ? [field, budget] : [reference, field],
    };
    return (
      <FieldOptions
        definition={{ ...definition, entities: [owner] }}
        field={field}
        installed={installed}
        onChange={(patch) => {
          const next = { ...field, ...patch };
          setField(next);
          updated = next;
        }}
      />
    );
  }
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          <App>
            <Scene />
          </App>
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
  const choose = async (label: string, option: string) => {
    await act(async () => {
      host
        .querySelector('[aria-label="' + label + '"]')!
        .dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
    });
    const item = document.querySelector<HTMLElement>('[title="' + option + '"]');
    expect(item, option).not.toBeNull();
    await act(async () => item!.click());
  };
  return { host, choose, latest: () => updated };
}

it('在设计器树表中仅选择可引用的其他对象', async () => {
  const { host, latest } = await mount({ ...reference, objectRef: null });
  await act(async () => host.querySelector<HTMLElement>('[aria-label="选择业务对象"]')!.click());
  const selector = '[data-row-key="' + project.objectKey + '"]';
  await vi.waitFor(() => expect(document.querySelector(selector)).not.toBeNull());
  const dialog = document.querySelector('[role="dialog"]')!;
  expect(dialog.textContent).toContain('全部业务对象');
  expect(dialog.textContent).toContain('办公管理');
  expect(dialog.textContent).not.toContain('出差申请');
  expect(dialog.textContent).not.toContain('请假单');
  await act(async () => {
    dialog.querySelector(selector)!.dispatchEvent(new MouseEvent('dblclick', { bubbles: true }));
  });
  expect(latest().objectRef).toEqual({
    objectKey: project.objectKey,
    version: project.version,
    properties: [],
  });
});

it('从对象详情勾选名称与属性，用所选属性配置同行过滤', async () => {
  const { choose, latest } = await mount({
    ...reference,
    objectRef: { objectKey: project.objectKey, version: project.version, properties: [] },
  });
  await choose('名称字段', '项目名称 · title');
  await choose('引用属性', '预算 · 小数');
  expect(latest().objectRef?.nameFieldId).toBe('projectTitle');
  expect(latest().objectRef?.properties).toEqual([
    { id: 'field:budget', type: 'DECIMAL', name: '预算' },
  ]);
  await choose('候选过滤', '预算');
  await choose('筛选来源', '费用 · budget');
  expect(latest().rules?.filter).toEqual({
    attribute: 'field:budget',
    operator: 'EQ',
    fieldId: budget.id,
    value: null,
  });
});

it('已发布引用可显式升级并保留名称字段', async () => {
  const { host, latest } = await mount(
    { ...reference, objectRef: { ...reference.objectRef!, version: 1 } },
    true,
  );
  const update = Array.from(host.querySelectorAll('button')).find((item) =>
    item.textContent?.includes('更新到 V2'),
  );
  await act(async () => update!.click());
  expect(latest().objectRef).toMatchObject({ version: 2, nameFieldId: title.id });
});

it('为小数字段指定同行单选引用的同类型属性', async () => {
  const { choose, latest } = await mount(budget);
  await choose('默认来源', '引用属性');
  await choose('引用字段', '项目 · ref');
  await choose('取值属性', '预算');
  expect(latest().rules).toMatchObject({
    defaultSource: 'REFERENCE',
    defaultFieldId: reference.id,
    referenceProperty: 'field:budget',
  });
});
