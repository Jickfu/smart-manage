// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { App, ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { OperationConfirmProvider } from '@/domain/common/component/OperationConfirmProvider';
import BillDesignPage from './BillDesignPage';
import { billDesignKeys } from './queryKeys';
import { billObjectKeys } from '../billObject/queryKeys';
import { featureQueryKeys } from '@/domain/sys/base/feature/queryKeys';
import { billDesignAccess } from './permissions';
import { newDefinition } from './model';
import { billDesignApi } from './api';
import type { BillDesignDetail } from './types';

const state = vi.hoisted(() => ({ admin: true }));
vi.mock('@/stores/user', () => ({
  selectIsAdministrator: () => false,
  useUserStore: Object.assign(() => state.admin, { getState: () => ({}) }),
}));
vi.mock('@/domain/common/page/tab/useBeforeCloseGuard', () => ({ useBeforeCloseGuard: vi.fn() }));
vi.mock('../billRuntime/BillPreview', () => ({ default: () => <div>运行端预览内容</div> }));
vi.mock('./api', () => ({
  billDesignApi: {
    list: vi.fn(),
    catalog: vi.fn(),
    detail: vi.fn(),
    plan: vi.fn(),
    save: vi.fn(),
    publish: vi.fn(),
  },
}));

let host: HTMLDivElement;
let root: Root;
let client: QueryClient;
let detail: BillDesignDetail;
beforeEach(() => {
  installJsdomBrowserStubs();
  state.admin = true;
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
  client = new QueryClient({ defaultOptions: { queries: { staleTime: Infinity, retry: false } } });
  const definition = newDefinition('demo.office', 'travel', '出差申请', 't_demo_travel');
  detail = {
    objectKey: definition.objectKey,
    name: definition.name,
    definition,
    version: 0,
    publishedVersion: 0,
  };
  client.setQueryData(['current-user-permissions', billDesignAccess.prefix], ['*']);
  client.setQueryData(billDesignKeys.list(), [detail]);
  client.setQueryData(billDesignKeys.catalog(), {
    apps: [{ name: '办公', domain: 'demo', app: 'office' }],
    plugins: [],
  });
  vi.mocked(billDesignApi.detail).mockResolvedValue(detail);
  vi.mocked(billDesignApi.list).mockResolvedValue([detail]);
});
afterEach(() => {
  act(() => root.unmount());
  host.remove();
  client.clear();
  vi.resetAllMocks();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

function render() {
  act(() =>
    root.render(
      <ConfigProvider
        theme={{ zeroRuntime: true, token: { motion: false } }}
        button={{ autoInsertSpace: false }}
      >
        <QueryClientProvider client={client}>
          <App>
            <OperationConfirmProvider>
              <BillDesignPage
                active
                appNumber="development"
                tabKey="design"
                title="单据设计器"
                componentKey="sys/development/bill-design"
              />
            </OperationConfirmProvider>
          </App>
        </QueryClientProvider>
      </ConfigProvider>,
    ),
  );
}
function button(name: string, scope: ParentNode = host) {
  return Array.from(scope.querySelectorAll('button')).find(
    (element) => element.textContent === name,
  )!;
}
const tick = () => new Promise((resolve) => setTimeout(resolve, 0));
function fill(input: HTMLInputElement, value: string) {
  act(() => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, value);
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
}
async function open() {
  render();
  await act(async () => {
    host.querySelector<HTMLButtonElement>('.sm-bd-summaries button')!.click();
    await tick();
  });
}
function drag(target: Element, type: string, transfer: object) {
  const event = new Event(type, { bubbles: true, cancelable: true });
  Object.defineProperty(event, 'dataTransfer', { value: transfer });
  target.dispatchEvent(event);
}

it('无管理员身份时即使权限缓存曾含通配权限，也不能打开或加载单据设计器', () => {
  state.admin = false;
  render();
  expect(host.textContent).toContain('无权打开单据设计器');
  expect(button('新建').disabled).toBe(true);
  expect(billDesignApi.detail).not.toHaveBeenCalled();
});

it('提交时可启用审批，停用提交会同时清除审批设置', async () => {
  await open();
  act(() => button('操作').click());
  await act(async () => {
    document
      .querySelector<HTMLInputElement>('[aria-label="操作"]')!
      .dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
  });
  await act(async () => document.querySelector<HTMLElement>('[title="提交"]')!.click());
  const operation = document.querySelector<HTMLButtonElement>('[aria-label="启用操作"]')!;
  const approval = document.querySelector<HTMLButtonElement>('[aria-label="提交时发起审批"]')!;
  expect(approval.disabled).toBe(true);
  act(() => operation.click());
  expect(approval.disabled).toBe(false);
  act(() => approval.click());
  expect(approval.getAttribute('aria-checked')).toBe('true');
  act(() => operation.click());
  expect(approval.disabled).toBe(true);
  expect(approval.getAttribute('aria-checked')).toBe('false');
  act(() => operation.click());
  act(() => approval.click());
  act(() => button('确定', document.body).click());
  vi.mocked(billDesignApi.save).mockImplementation(async ({ definition }) => ({
    ...detail,
    definition,
    version: 1,
  }));
  await act(async () => {
    button('保存草稿').click();
    await tick();
  });
  expect(vi.mocked(billDesignApi.save).mock.calls[0]?.[0].definition).toMatchObject({
    operations: ['save', 'submit'],
    workflowEnabled: true,
  });
});

it('从工具箱拖入字段后可撤销和重做，并恢复对应属性面板', async () => {
  await open();
  expect(button('文本')).toBeUndefined();
  act(() => host.querySelector<HTMLElement>('.sm-bd-block')!.click());
  const transfer = { setData: vi.fn() };
  act(() => drag(button('文本'), 'dragstart', transfer));
  act(() => drag(host.querySelector('.sm-bd-block')!, 'drop', transfer));
  expect(host.querySelector('.sm-bd-field')).not.toBeNull();
  expect(button('预检发布').disabled).toBe(true);
  act(() => button('撤销').click());
  expect(host.querySelector('.sm-bd-field')).toBeNull();
  act(() => button('重做').click());
  expect(host.querySelector('.sm-bd-field')).not.toBeNull();
  expect(host.querySelector('input[aria-label="字段名称"]')).not.toBeNull();
});

it('调整字段并保存后按保存版本预检和发布，同时刷新业务对象目录及引用版本', async () => {
  await open();
  act(() => host.querySelector<HTMLElement>('.sm-bd-block')!.click());
  act(() => button('文本').click());
  const field = host.querySelector<HTMLInputElement>('input[aria-label="字段名称"]')!;
  fill(field, '事由');
  expect(host.querySelector('.sm-bd-field')?.textContent).toContain('事由');
  vi.mocked(billDesignApi.save).mockImplementation(async ({ definition }) => ({
    ...detail,
    version: 1,
    definition,
  }));
  await act(async () => {
    button('保存草稿').click();
    await tick();
  });
  expect(vi.mocked(billDesignApi.save).mock.calls[0]?.[0]).toMatchObject({
    version: 0,
    definition: { entities: [{ fields: [{ name: '事由' }] }] },
  });
  expect(button('保存草稿').disabled).toBe(true);
  expect(button('撤销').disabled).toBe(false);
  act(() => button('预览').click());
  expect(document.body.textContent).toContain('运行端预览内容');
  act(() => button('关闭', document.body).click());
  vi.mocked(billDesignApi.plan).mockResolvedValue(['创建 t_demo_travel']);
  await act(async () => {
    button('预检发布').click();
    await tick();
  });
  expect(document.body.textContent).toContain('创建 t_demo_travel');
  expect(billDesignApi.publish).not.toHaveBeenCalled();
  client.setQueryData(billObjectKeys.lists(), []);
  const catalogKey = [...featureQueryKeys.all, 'workflow', 'businesses'];
  client.setQueryData(catalogKey, []);
  client.setQueryData(billObjectKeys.detail(detail.objectKey, 1), { version: 1 });
  const saved = vi.mocked(billDesignApi.save).mock.calls[0]![0].definition;
  vi.mocked(billDesignApi.publish).mockResolvedValue({
    ...detail,
    definition: saved,
    version: 2,
    publishedVersion: 1,
  });
  await act(async () => {
    button('发布', document.body).click();
    await tick();
  });
  expect(vi.mocked(billDesignApi.publish).mock.calls[0]?.[0]).toEqual({
    objectKey: 'demo.office.travel',
    version: 1,
  });
  expect(host.textContent).toContain('已发布 V1');
  expect(client.getQueryState(billObjectKeys.lists())?.isInvalidated).toBe(true);
  expect(client.getQueryState(catalogKey)?.isInvalidated).toBe(true);
  expect(client.getQueryState(billObjectKeys.detail(detail.objectKey, 1))?.isInvalidated).toBe(
    true,
  );
});

it('目录刷新发现版本冲突时保留本地画布并禁止沿用其他人的版本覆盖', async () => {
  await open();
  act(() => host.querySelector<HTMLElement>('.sm-bd-block')!.click());
  act(() => button('日期').click());
  await act(async () => {
    client.setQueryData(billDesignKeys.list(), [{ ...detail, version: 1 }]);
    await tick();
  });
  expect(host.textContent).toContain('草稿已更新，请刷新');
  expect(button('保存草稿').disabled).toBe(true);
  expect(host.querySelector('.sm-bd-field')?.textContent).toContain('日期');
});

it('控件按当前容器切换，字段选中时只保留大纲与实体，返回上级后再次新增', async () => {
  await open();
  const panel = host.querySelector<HTMLElement>('.sm-bd-block')!;
  act(() => panel.click());
  expect(button('卡片')).toBeUndefined();
  act(() => button('文本').click());
  const toolbox = host.querySelector('[aria-label="设计工具"]')!;
  expect(
    Array.from(toolbox.querySelectorAll('[role="tab"]')).map((item) => item.textContent),
  ).toEqual(['大纲', '实体']);
  const path = host.querySelector('.sm-bd-path')!;
  act(() => button('基本信息', path).click());
  act(() => button('文本').click());
  expect(host.querySelectorAll('.sm-bd-field')).toHaveLength(2);
  expect(host.querySelector('.sm-bd-field > .sm-edit-field-content input')).not.toBeNull();
  act(() => button('撤销').click());
  expect(host.querySelectorAll('.sm-bd-field')).toHaveLength(1);
  act(() => button('重做').click());
  expect(host.querySelectorAll('.sm-bd-field')).toHaveLength(2);
});

it('已发布字段锁定业务键、物理列和类型，仍可调整标题', async () => {
  const field = {
    id: 'subject',
    key: 'subject',
    name: '事由',
    type: 'TEXT' as const,
    column: 'subject',
  };
  detail.definition.entities[0]!.fields.push(field);
  detail.definition.layout.children![0]!.children!.push({
    id: 'subjectCtl',
    type: 'Field',
    fieldId: 'subject',
  });
  detail.installed = structuredClone(detail.definition);
  detail.publishedVersion = 1;
  await open();
  act(() => host.querySelector<HTMLElement>('.sm-bd-field')!.click());
  const props = host.querySelector('[aria-label="属性设置"]')!;
  expect(props.querySelector('[aria-label="字段名称"]')).not.toBeNull();
  for (const label of ['物理列', '字段业务键', '字段类型', '必填'])
    expect(props.querySelector('[aria-label="' + label + '"]')).toBeNull();
  expect(props.textContent).toContain('已发布');
});

async function openEnum(duplicate = false) {
  const options = [{ value: 'A', label: '境内' }];
  detail.definition.entities[0]!.fields.push({
    id: 'method',
    key: 'method',
    name: '类型',
    type: 'ENUM',
    column: 'method',
    options,
  });
  detail.definition.layout.children![0]!.children!.push({
    id: 'methodControl',
    type: 'Field',
    fieldId: 'method',
  });
  detail.installed = structuredClone(detail.definition);
  detail.publishedVersion = 1;
  if (duplicate) options.push({ value: 'A', label: '临时选项' });
  await open();
  act(() => host.querySelector<HTMLElement>('.sm-bd-field')!.click());
  return host.querySelector('[aria-label="属性设置"]')!;
}

it('新增枚举编码以已发布的编码开头时可继续输入', async () => {
  const props = await openEnum();
  act(() => button('添加枚举项', props).click());
  const input = props.querySelector<HTMLInputElement>('[aria-label="枚举编码 2"]')!;
  fill(input, 'A');
  expect(props.querySelector<HTMLInputElement>('[aria-label="枚举编码 1"]')!.disabled).toBe(true);
  expect(input.disabled).toBe(false);
  fill(input, 'A1');
  expect(input.value).toBe('A1');
});

it('重开有重复编码的草稿时可移除多余项，保留发布项', async () => {
  const props = await openEnum(true);
  expect(button('撤销').disabled).toBe(true);
  expect(props.querySelector<HTMLInputElement>('[aria-label="枚举编码 2"]')!.disabled).toBe(false);
  act(() => button('移除', props).click());
  expect(props.querySelector('[aria-label="枚举编码 2"]')).toBeNull();
  expect(props.querySelector<HTMLInputElement>('[aria-label="枚举编码 1"]')!.disabled).toBe(true);
  expect(props.querySelector<HTMLInputElement>('[aria-label="枚举显示名 1"]')!.value).toBe('境内');
  expect(button('移除', props)).toBeUndefined();
});

it('仅有标准分区时不提供无效的根布局设置，混排时说明作用范围', async () => {
  const rootLayout = detail.definition.layout;
  rootLayout.children = [
    { id: 'first', type: 'Card', children: rootLayout.children },
    { id: 'second', type: 'Card', children: [] },
  ];
  await open();
  const props = host.querySelector('[aria-label="属性设置"]')!;
  const layout = Array.from(props.querySelectorAll<HTMLElement>('[role="tab"]')).find(
    (item) => item.textContent === '布局',
  )!;
  act(() => layout.click());
  expect(props.textContent).toContain('卡片按大纲顺序');
  expect(props.querySelector('[aria-label="排列方向"]')).toBeNull();
  act(() => button('伸缩容器').click());
  expect(props.querySelector('[aria-label="排列方向"]')).not.toBeNull();
  expect(props.textContent).not.toContain('卡片按大纲顺序');
  const path = host.querySelector('.sm-bd-path')!;
  act(() => button('页面主体（Flex）', path).click());
  expect(props.textContent).toContain('连续的非卡片控件');
  expect(props.querySelector('[aria-label="排列方向"]')).not.toBeNull();
});

it('修改未发布字段类型并保存，同步列表能力且保留列设置', async () => {
  detail.definition.entities[0]!.fields.push({
    id: 'owner',
    key: 'owner',
    name: '申请人',
    type: 'TEXT',
    column: 'owner',
  });
  detail.definition.layout.children![0]!.children!.push({
    id: 'ownerControl',
    type: 'Field',
    fieldId: 'owner',
  });
  detail.definition.listFields = ['owner'];
  detail.definition.listView = {
    columns: [
      { id: 'ownerColumn', path: 'owner', title: '申请人姓名', sortable: true, filterable: true },
    ],
    quick: [],
    common: ['owner'],
    advanced: [],
    fixedFilters: [],
    defaultFilters: [],
  };
  await open();
  act(() => host.querySelector<HTMLElement>('.sm-bd-field')!.click());
  const select = host.querySelector<HTMLElement>('[aria-label="字段类型"]')!;
  function press(key: string, keyCode: number) {
    act(() => select.dispatchEvent(new KeyboardEvent('keydown', { bubbles: true, key, keyCode })));
  }
  press('Enter', 13);
  press('ArrowUp', 38);
  press('ArrowUp', 38);
  press('Enter', 13);
  vi.mocked(billDesignApi.save).mockImplementation(async ({ definition }) => ({
    ...detail,
    version: 1,
    definition,
  }));
  await act(async () => {
    button('保存草稿').click();
    await tick();
  });
  const saved = vi.mocked(billDesignApi.save).mock.calls[0]?.[0].definition;
  expect(saved?.entities[0]?.fields[0]?.type).toBe('USER');
  expect(saved?.listView).toMatchObject({
    columns: [
      { id: 'ownerColumn', path: 'owner', title: '申请人姓名', sortable: false, filterable: false },
    ],
    common: ['owner'],
  });
});
