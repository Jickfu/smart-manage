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

async function mount(initial: BillField, installed = false, object = detail) {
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
  client.setQueryData(billObjectKeys.detail(project.objectKey, project.version), object);
  vi.spyOn(billObjectApi, 'list').mockResolvedValue(catalog);
  onTestFinished(() => {
    act(() => root.unmount());
    host.remove();
    client.clear();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });
  const owner = definition.entities[0]!;
  owner.fields = initial.id === 'ref' ? [initial, budget] : [reference, initial];
  let updated = definition;
  function Scene() {
    const [model, setModel] = useState(definition);
    const field = model.entities[0]!.fields.find((item) => item.id === initial.id)!;
    const change = (mutate: (value: typeof model) => void) => {
      updated = structuredClone(model);
      mutate(updated);
      setModel(updated);
    };
    return (
      <FieldOptions
        definition={model}
        field={field}
        installed={installed}
        change={change}
        onChange={(patch) =>
          change((draft) =>
            Object.assign(draft.entities[0]!.fields.find((item) => item.id === initial.id)!, patch),
          )
        }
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
  const choose = async (label: string, option: string, query?: string) => {
    const scope = document.querySelector('[role="dialog"]') ?? host;
    await act(async () => {
      scope
        .querySelector('[aria-label="' + label + '"]')!
        .dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
    });
    if (query) {
      const input = scope.querySelector<HTMLInputElement>('input[aria-label="' + label + '"]')!;
      await act(async () => {
        Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
          input,
          query,
        );
        input.dispatchEvent(new Event('input', { bubbles: true }));
      });
    }
    // 多选已勾选项同时出现在标签和弹层，选项操作只点击浮层中的候选。
    const item = [...document.querySelectorAll<HTMLElement>('[title="' + option + '"]')].find(
      (candidate) => !scope.contains(candidate),
    );
    expect(item, option).toBeDefined();
    await act(async () => item!.click());
  };
  const open = async (label: string) => {
    await act(async () => host.querySelector<HTMLElement>('[aria-label="' + label + '"]')!.click());
    return document.querySelector<HTMLElement>('[role="dialog"]')!;
  };
  return {
    host,
    choose,
    open,
    model: () => updated,
    latest: () => updated.entities[0]!.fields.find((item) => item.id === initial.id)!,
  };
}

async function click(scope: HTMLElement, title: string) {
  const item = [...scope.querySelectorAll('button')].find(
    (button) => button.textContent?.replaceAll(' ', '') === title,
  );
  expect(item, title).toBeDefined();
  await act(async () => item!.click());
}

it('组合过滤只在确认后替换旧条件，取消后原始文本匹配保持不变', async () => {
  const filter = { attribute: 'field:budget', operator: 'EQ' as const, value: '0100' };
  const { open, latest, choose } = await mount({ ...reference, rules: { filter } });
  const dialog = await open('配置候选过滤');
  expect(dialog.textContent).toContain('文本比较');
  await click(dialog, '添加分组');
  expect(dialog.textContent).toContain('分组 1');
  await click(dialog, '取消');
  expect(latest().rules).toEqual({ filter });
  const editing = await open('配置候选过滤');
  await choose('比较方式', '大于等于');
  await choose('取值来源', '字段或属性');
  await choose('取值字段', '单据头 / 费用 · budget');
  expect(editing.querySelector<HTMLInputElement>('input[type="checkbox"]')?.disabled).toBe(true);
  await click(editing, '确定');
  expect(latest().rules?.filter).toBeUndefined();
  expect(latest().rules?.selection?.base).toEqual({
    match: 'ALL',
    conditions: [{ attribute: 'field:budget', operator: 'GE', fieldId: budget.id }],
  });
});

it('从来源属性树生成携带映射，切换为持续计算时取消原有默认来源', async () => {
  const { open, model, choose } = await mount(reference);
  const dialog = await open('配置字段携带');
  const node = dialog.querySelector<HTMLElement>('[title="预算 · amount · 小数"]');
  expect(node).not.toBeNull();
  await act(async () => node!.click());
  await click(dialog, '添加所选（1）');
  await choose('接收字段', '费用');
  await choose('填入方式', '仅补空值');
  expect(model().entities[0]!.fields[1]!.rules).toBeUndefined();
  await click(dialog, '确定');
  expect(model().entities[0]!.fields[1]!.rules).toMatchObject({
    defaultSource: 'REFERENCE',
    defaultFieldId: 'ref',
    referenceProperty: 'field:budget',
    onlyEmpty: true,
  });
  const reopened = await open('配置字段携带');
  await choose('填入方式', '持续计算');
  await click(reopened, '确定');
  expect(model().entities[0]!.fields[1]!.rules?.defaultSource).toBeUndefined();
  expect(model().rules?.[0]).toMatchObject({
    action: 'ASSIGN',
    targetId: 'budget',
    whenTrue: { kind: 'FIELD', fieldId: 'ref', property: 'field:budget' },
  });
});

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
  await choose('引用属性', '预算 · amount · 小数');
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

it('引用属性按业务键区分同名字段，筛选时搜索编码且只持久化公开属性', async () => {
  const object = {
    ...detail,
    fields: [
      ...detail.fields,
      {
        ...title,
        id: 'annualBudget',
        key: 'yearAmount',
        name: '预算',
        type: 'DECIMAL',
      },
    ],
  };
  const { choose, latest } = await mount(reference, false, object);
  await choose('引用属性', '预算 · yearAmount · 小数', 'yearAmount');
  expect(latest().objectRef?.properties[1]).toEqual({
    id: 'field:annualBudget',
    name: '预算',
    type: 'DECIMAL',
  });
  await choose('候选过滤', '预算 · yearAmount', 'yearAmount');
  expect(latest().rules?.filter?.attribute).toBe('field:annualBudget');
});

it('同名同编码的资料字段与系统名称可分别搜索、选中并按稳定标识保存', async () => {
  const object = {
    ...detail,
    fields: [...detail.fields, { ...title, id: 'equipmentName', key: 'name', name: '名称' }],
  };
  const { choose, latest } = await mount(reference, false, object);
  await choose('引用属性', '名称 · name · 文本');
  await choose('候选过滤', '名称 · field:equipmentName', 'name');
  expect(latest().rules?.filter?.attribute).toBe('field:equipmentName');
  await choose('候选过滤', '名称 · name', '名称');
  expect(latest().rules?.filter?.attribute).toBe('name');
});

it('旧版引用保留已选名称和失效属性，显式清理前不允许把无效绑定带入新版', async () => {
  const { host, latest, choose } = await mount(
    {
      ...reference,
      objectRef: {
        ...reference.objectRef!,
        version: 1,
        nameFieldId: 'oldTitle',
        properties: [
          { id: 'field:budget', name: '旧预算', type: 'DECIMAL' },
          { id: 'field:removed', name: '计划金额', type: 'DECIMAL' },
        ],
      },
    },
    true,
  );
  expect(host.textContent).toContain('已失效 · oldTitle');
  expect(host.textContent).toContain('旧预算');
  expect(host.textContent).toContain('已失效 · 计划金额');
  const upgrade = Array.from(host.querySelectorAll('button')).find((item) =>
    item.textContent?.includes('更新到 V2'),
  );
  expect(upgrade!.disabled).toBe(true);
  expect(latest().objectRef?.version).toBe(1);
  await choose('引用属性', '已失效 · 计划金额 · field:removed · 小数');
  expect(latest().objectRef?.properties).toEqual([
    {
      id: 'field:budget',
      name: '旧预算',
      type: 'DECIMAL',
    },
  ]);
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
