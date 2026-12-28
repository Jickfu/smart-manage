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
                appNumber="base"
                tabKey="design"
                title="单据设计器"
                componentKey="sys/base/bill-design"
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

it('从工具箱拖入、撤销、调整字段并保存，再按保存版本预检和确认发布', async () => {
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
  const field = host.querySelector<HTMLInputElement>('input[aria-label="字段名称"]')!;
  act(() => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(field, '事由');
    field.dispatchEvent(new Event('input', { bubbles: true }));
  });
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
