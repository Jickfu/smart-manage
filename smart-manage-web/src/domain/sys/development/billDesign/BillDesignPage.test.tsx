// @vitest-environment jsdom
import { chooseJsonFile } from '@/test/chooseJsonFile';
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { App, ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { OperationConfirmProvider } from '@/domain/common/component/OperationConfirmProvider';
import BillDesignPage from './BillDesignPage';
import { billDesignKeys } from './queryKeys';
import { billObjectKeys } from '../billObject/queryKeys';
import { numberRuleQueryKeys } from '@/domain/sys/base/numberRule/queryKeys';
import { roleQueryKeys } from '@/domain/sys/base/role/queryKeys';
import { featureQueryKeys } from '@/domain/sys/base/feature/queryKeys';
import { billDesignAccess } from './permissions';
import { newDefinition } from './model';
import { encodePackage } from './transfer';
import { billDesignApi } from './api';
import { templateApi, type BillTemplate } from './templateApi';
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
    evolution: vi.fn(),
    receipt: vi.fn(),
    receipts: vi.fn(),
    history: vi.fn(),
    historyPreview: vi.fn(),
    historyCandidate: vi.fn(),
    restoreHistory: vi.fn(),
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

function render(context?: Record<string, string>, active = true) {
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
                context={context}
                active={active}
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
async function waitForText(value: string) {
  await vi.waitFor(async () => {
    await act(tick);
    expect(document.body.textContent).toContain(value);
  });
}
async function command(label: string) {
  await act(async () => {
    button(label, document)!.click();
    await tick();
  });
}
async function open() {
  render();
  await act(async () => {
    host.querySelector<HTMLButtonElement>('.sm-bd-summaries button')!.click();
    await tick();
  });
}
async function openMoreItem(label: string) {
  await act(async () => {
    button('更多').click();
    await tick();
  });
  const item = Array.from(document.querySelectorAll<HTMLElement>('[role="menuitem"]')).find(
    (element) => element.textContent === label,
  );
  await act(async () => {
    item!.click();
    await tick();
  });
}

it('发布业务模板使用编辑会话读取的正式版本与名称，不传草稿定义', async () => {
  detail.installed = { ...detail.definition, name: '正式申请' };
  detail.publishedVersion = 3;
  client.setQueryData(billDesignKeys.templates(), []);
  vi.spyOn(templateApi, 'list').mockResolvedValue([]);
  const publish = vi.spyOn(templateApi, 'publish').mockResolvedValue();
  await open();
  await openMoreItem('保存为业务模板');
  fill(document.querySelector<HTMLInputElement>('input[aria-label="模板编码"]')!, 'trip_request');
  await act(async () => {
    button('发布模板', document).click();
    await tick();
  });
  expect(publish.mock.calls[0]?.[0]).toEqual({
    name: '正式申请',
    number: 'trip_request',
    description: '',
    coverage: 'APPLICATION',
    sourceKey: detail.objectKey,
    publishedVersion: 3,
  });
});

it('模板更新只有在每项冲突明确选择后才能合入草稿', async () => {
  const revision = { objectKey: detail.objectKey, version: detail.version };
  client.setQueryData(billDesignKeys.review(revision), {
    number: 'trip',
    sourceKey: 'demo.office.source',
    publishedVersion: 5,
    adopted: 1,
    revision: 2,
    newTables: [
      { id: 'costs', name: '费用明细', tableName: 't_demo_travel' },
      { id: 'old', name: '已删除明细', tableName: 't_demo_old', conflictPath: 'entities[old]' },
    ],
    changes: [
      {
        path: 'entities[old]',
        base: '旧明细',
        local: '（不存在）',
        incoming: '新明细',
        action: 'CONFLICT',
      },
    ],
  });
  const apply = vi.spyOn(templateApi, 'apply').mockResolvedValue();
  await open();
  await openMoreItem('模板来源与更新');
  const confirm = button('合入草稿', document);
  expect(confirm.disabled).toBe(true);
  const field = document.querySelector<HTMLElement>('[aria-label="处理冲突 分录 / 已删除明细"]')!;
  act(() => field.dispatchEvent(new MouseEvent('mousedown', { bubbles: true })));
  const option = Array.from(document.querySelectorAll<HTMLElement>('.ant-select-item-option')).find(
    (element) => element.textContent === '保留本地',
  );
  act(() => option!.click());
  expect(confirm.disabled).toBe(true);
  expect(document.body.textContent).toContain('实体表名不能重复');
  expect(document.querySelector('[aria-label="已删除明细表名"]')).toBeNull();
  fill(
    document.querySelector<HTMLInputElement>('input[aria-label="费用明细表名"]')!,
    't_demo_costs',
  );
  expect(confirm.disabled).toBe(false);
  await act(async () => {
    confirm.click();
    await tick();
  });
  expect(apply.mock.calls[0]?.[0]).toEqual({
    ...revision,
    revision: 2,
    choices: { 'entities[old]': 'LOCAL' },
    tables: { costs: 't_demo_costs' },
  });
  expect(billDesignApi.publish).not.toHaveBeenCalled();
});

it('模板更新过程中目录换版，同一路径的冲突和新增表名须重新核对', async () => {
  const key = billDesignKeys.review({ objectKey: detail.objectKey, version: detail.version });
  const review = {
    number: 'trip',
    sourceKey: 'demo.office.source',
    publishedVersion: 5,
    adopted: 1,
    revision: 2,
    newTables: [{ id: 'costs', name: '费用明细', tableName: 't_demo_source_cost' }],
    changes: [
      { path: 'name', base: '申请', local: '出差申请', incoming: '差旅申请', action: 'CONFLICT' },
    ],
  };
  client.setQueryData(key, review);
  await open();
  await openMoreItem('模板来源与更新');
  const field = document.querySelector<HTMLElement>('[aria-label="处理冲突 名称"]')!;
  act(() => field.dispatchEvent(new MouseEvent('mousedown', { bubbles: true })));
  const option = Array.from(document.querySelectorAll<HTMLElement>('.ant-select-item-option')).find(
    (element) => element.textContent === '采用模板',
  );
  act(() => option!.click());
  const table = document.querySelector<HTMLInputElement>('input[aria-label="费用明细表名"]')!;
  fill(table, 't_demo_newcost');
  expect(button('合入草稿', document).disabled).toBe(false);
  await act(async () => {
    client.setQueryData(key, { ...review, revision: 3, publishedVersion: 6 });
    await tick();
  });
  expect(button('合入草稿', document).disabled).toBe(true);
  expect(table.value).toBe('t_demo_source_cost');
});

it('发布模板期间收回管理权限后允许工作台继续定位，恢复权限也不重开原窗口', async () => {
  detail.installed = detail.definition;
  detail.publishedVersion = 3;
  client.setQueryData(billDesignKeys.templates(), []);
  await open();
  await openMoreItem('保存为业务模板');
  expect(button('发布模板', document)).toBeDefined();
  await act(async () => {
    const permissions = billDesignAccess.permissions;
    client.setQueryData(
      ['current-user-permissions', billDesignAccess.prefix],
      [
        permissions.list,
        permissions.catalog,
        permissions.detail,
        permissions.templates,
        permissions.publish,
      ],
    );
    await tick();
  });
  expect(document.body.textContent).not.toContain('发布模板');
  render({ objectKey: detail.objectKey, view: 'list', revision: '2' });
  expect(host.querySelector('.sm-bd-list-canvas')).toBeTruthy();
  await act(async () => {
    client.setQueryData(['current-user-permissions', billDesignAccess.prefix], ['*']);
    await tick();
  });
  expect(button('发布模板', document)).toBeUndefined();
});

it('从新建单据浏览模板后直接返回，保留已填写的名称、编码和自定义表名', async () => {
  client.setQueryData(billDesignKeys.templates(), []);
  render({ intent: 'new', application: 'demo.office', revision: '1' });
  await act(tick);
  const input = (label: string) =>
    document.querySelector<HTMLInputElement>(`input[aria-label="${label}"]`)!;
  fill(input('单据名称'), '外出申请');
  fill(input('单据编码'), 'outing');
  fill(input('主表名'), 't_demo_custom');
  act(() => button('从模板或已有对象创建', document).click());
  await act(tick);
  act(() => button('关闭', document).click());
  await act(tick);
  expect(input('单据名称').value).toBe('外出申请');
  expect(input('单据编码').value).toBe('outing');
  expect(input('主表名').value).toBe('t_demo_custom');
});

async function openTemplateCopy() {
  const workspaceGroupId = '9007199254740993';
  const template: BillTemplate = {
    number: 'trip',
    name: '差旅模板',
    sourceKey: detail.objectKey,
    objectKind: 'BILL',
    description: '',
    coverage: 'APPLICATION',
    version: 4,
    enabled: true,
    consumers: [],
    publishedVersion: 7,
    revision: 2,
  };
  const source = { number: template.number, revision: 2 };
  const definition = structuredClone(detail.definition);
  definition.entities.push({
    id: 'costs',
    key: 'tripCost',
    name: '预计费用',
    fields: [],
    tableName: 't_demo_original_costs',
  });
  client.setQueryData(billDesignKeys.templates(), [
    template,
    { ...template, number: 'hidden', sourceKey: 'demo.another.trip' },
  ]);
  client.setQueryData(billDesignKeys.source(source), { definition, dependencies: [] });
  vi.spyOn(templateApi, 'list').mockResolvedValue([template]);
  const copy = vi.spyOn(templateApi, 'copy').mockResolvedValue();
  render({ intent: 'new', application: 'demo.office', workspaceGroupId, revision: '1' });
  await act(tick);
  act(() => button('从模板或已有对象创建', document).click());
  const uses = Array.from(document.querySelectorAll('button')).filter(
    (element) => element.textContent === '使用',
  );
  expect(uses.map((element) => element.disabled)).toEqual([false, true]);
  act(() => uses[0]!.click());
  return { source, copy, workspaceGroupId, definition };
}

it('模板复制遇到目录和列表后台刷新失败时保留录入，明确撤权时移除表单', async () => {
  const { source } = await openTemplateCopy();
  const amount = () => document.querySelector<HTMLInputElement>('input[aria-label="预计费用表名"]');
  fill(amount()!, 't_demo_saved_costs');
  const timeout = new ApiError({ source: 'TIMEOUT', message: '读取超时' });
  vi.mocked(billDesignApi.list).mockRejectedValueOnce(timeout);
  vi.mocked(billDesignApi.catalog).mockRejectedValueOnce(timeout);
  vi.spyOn(templateApi, 'preview').mockRejectedValueOnce(timeout);
  await act(async () => {
    await Promise.all([
      client.refetchQueries({ queryKey: billDesignKeys.list() }),
      client.refetchQueries({ queryKey: billDesignKeys.catalog() }),
      client.refetchQueries({ queryKey: billDesignKeys.source(source) }),
    ]);
    await tick();
  });
  expect(amount()?.value).toBe('t_demo_saved_costs');
  vi.mocked(billDesignApi.catalog).mockRejectedValueOnce(
    new ApiError({ source: 'HTTP', httpStatus: 403, message: '无权访问' }),
  );
  await act(async () => {
    await client.refetchQueries({ queryKey: billDesignKeys.catalog() });
    await tick();
  });
  expect(amount()).toBeNull();
});

it('从工作台按限定应用使用业务模板，分别命名主表和分录，只提交来源版本与目标身份', async () => {
  const { source, copy, workspaceGroupId, definition } = await openTemplateCopy();
  fill(document.querySelector<HTMLInputElement>('input[aria-label="单据编码"]')!, 'trip_copy');
  const amount = document.querySelector<HTMLInputElement>('input[aria-label="预计费用表名"]')!;
  expect(amount.value).toBe('t_demo_trip_copy_trip_cost');
  const target = amount.closest('[role="dialog"]')!;
  fill(amount, 't_demo_trip_copy');
  act(() => button('保存草稿', target).click());
  expect(copy).not.toHaveBeenCalled();
  expect(document.body.textContent).toContain('实体表名不能重复');
  fill(amount, 't_demo_new_costs');
  await act(async () => {
    button('保存草稿', target).click();
    await tick();
  });
  expect(copy.mock.calls[0]?.[0]).toEqual({
    source,
    objectKey: 'demo.office.trip_copy',
    workspaceGroupId,
    name: '出差申请',
    tables: { [definition.entities[0]!.id]: 't_demo_trip_copy', costs: 't_demo_new_costs' },
  });
  expect(billDesignApi.save).not.toHaveBeenCalled();
  expect(billDesignApi.detail).toHaveBeenCalledWith('demo.office.trip_copy', expect.anything());
});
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

it('根属性可设置业务能力，整单附件位于大纲与画布末尾，不生成实体字段', async () => {
  await open();
  const props = host.querySelector('[aria-label="属性设置"]')!;
  expect(props.textContent).toContain('业务设置');
  expect(props.textContent).toContain('权限控制');
  const toggle = props.querySelector<HTMLButtonElement>('[aria-label="整单附件"]')!;
  await act(async () => toggle.click());
  expect(props.querySelector('[aria-label="附件件数上限"]')).not.toBeNull();
  expect(host.querySelector('.sm-bd-canvas')!.textContent).toContain('示例材料.pdf');
  const title = host.querySelector<HTMLElement>('.sm-bd-canvas [data-control=":attachments"]')!;
  await act(async () => title.click());
  expect(props.textContent).toContain('附件属性');
  expect(host.querySelector('.sm-bd-path')!.textContent).toContain('附件');
  expect(host.querySelector('.sm-bd-outline')!.textContent).toContain('附件');
  await act(async () => props.querySelector<HTMLButtonElement>('[aria-label="整单附件"]')!.click());
  expect(host.querySelector('.sm-bd-canvas')!.textContent).not.toContain('示例材料.pdf');
});

it('画布、大纲与属性共用按钮名和顺序，停用按钮后不留下无效选中项', async () => {
  detail.definition.operations.push('submit');
  detail.definition.commands = [
    {
      id: 'check',
      name: '检查申请',
      operation: 'validate',
      icon: 'check',
      enabled: true,
      positions: ['edit'],
    },
    { id: 'draft', name: '保存申请', operation: 'save', enabled: true, positions: ['edit'] },
  ];
  await open();
  const bar = host.querySelector('.sm-bd-canvas .sm-edit-header-actions')!;
  const labels = () => Array.from(bar.querySelectorAll('button'), (element) => element.textContent);
  expect(labels()).toEqual(['检查申请', '保存申请', '提交', '退出']);
  expect(button('检查申请', bar).querySelector('svg')).not.toBeNull();
  await act(async () => button('检查申请', bar).click());
  expect(host.querySelector('.sm-bd-outline')!.textContent).toContain('检查申请保存申请提交退出');
  expect(host.querySelector('.sm-bd-path')!.textContent).toContain('操作栏检查申请');
  expect(host.querySelector('.sm-bd-property-head')!.textContent).toBe('检查申请');
  await command('配置操作');
  const focused = document.querySelector<HTMLElement>('.sm-bd-binding[data-focused="true"]')!;
  expect(focused.querySelector<HTMLInputElement>('[aria-label="操作编码"]')!.value).toBe('check');
  await act(async () =>
    focused.querySelector<HTMLButtonElement>('[aria-label="启用按钮"]')!.click(),
  );
  await command('确定');
  expect(labels()).toEqual(['保存申请', '提交', '退出']);
  expect(host.querySelector('.sm-bd-property-head')!.textContent).toBe('操作栏');
  await command('撤销');
  expect(labels()).toEqual(['检查申请', '保存申请', '提交', '退出']);
  expect(host.querySelector('.sm-bd-property-head')!.textContent).toBe('检查申请');
  expect(billDesignApi.save).not.toHaveBeenCalled();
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

async function openSplitDialog() {
  await open();
  for (const tool of ['文本', '日期']) {
    act(() => host.querySelector<HTMLElement>('.sm-bd-block')!.click());
    act(() => button(tool).click());
  }
  await command('调整布局');
  return document.querySelector('[role="dialog"]')!;
}

it('调整布局弹框内的撤销快捷键不修改底层画布，关闭后画布仍可撤销', async () => {
  const dialog = await openSplitDialog();
  function undo(target: HTMLElement) {
    act(() => {
      target.focus();
      target.dispatchEvent(
        new KeyboardEvent('keydown', { bubbles: true, key: 'z', ctrlKey: true }),
      );
    });
  }
  const cancel = button('取消', dialog);
  undo(cancel);
  expect(host.querySelectorAll('.sm-bd-field')).toHaveLength(2);
  expect(button('确定', dialog).disabled).toBe(false);
  act(() => cancel.click());
  undo(host.querySelector<HTMLElement>('.sm-bd-block')!);
  expect(host.querySelectorAll('.sm-bd-field')).toHaveLength(1);
});

it('确认拆分字段面板后，单次撤销和重做恢复字段归属与选中面板', async () => {
  const dialog = await openSplitDialog();
  const selectAll = dialog.querySelector<HTMLInputElement>('.sm-bd-arrange-title input')!;
  act(() => selectAll.click());
  expect(button('确定', dialog).disabled).toBe(true);
  expect(dialog.textContent).toContain('至少保留一个字段');
  act(() => dialog.querySelector<HTMLInputElement>('.sm-bd-arrange-items input')!.click());
  expect(button('确定', dialog).disabled).toBe(false);
  const panels = () =>
    Array.from(host.querySelectorAll('.sm-bd-block'), (panel) =>
      Array.from(
        panel.querySelectorAll<HTMLElement>('.sm-bd-field'),
        (field) => field.dataset.control,
      ),
    );
  const [first, second] = panels()[0]!;
  fill(dialog.querySelector<HTMLInputElement>('[aria-label="新容器名称"]')!, '时间信息');
  act(() => button('确定', dialog).click());
  expect(panels()).toEqual([[first], [second]]);
  expect(host.querySelector('.sm-bd-path')?.textContent).toContain('时间信息');
  act(() => button('撤销').click());
  expect(panels()).toEqual([[first, second]]);
  expect(
    host.querySelector<HTMLElement>('.sm-bd-field[data-selected="true"]')?.dataset.control,
  ).toBe(second);
  act(() => button('重做').click());
  expect(panels()).toEqual([[first], [second]]);
  expect(host.querySelector('.sm-bd-path')?.textContent).toContain('时间信息');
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
  vi.mocked(billDesignApi.evolution).mockResolvedValue({
    changes: ['创建 t_demo_travel'],
    steps: [],
    issues: [],
    fills: [],
    fingerprint: 'initial',
  });
  await act(async () => {
    button('预检发布').click();
    await tick();
  });
  expect(document.body.textContent).toContain('创建 t_demo_travel');
  expect(billDesignApi.publish).not.toHaveBeenCalled();
  client.setQueryData(billObjectKeys.lists(), []);
  const catalogKey = [...featureQueryKeys.all, 'workflow', 'businesses'];
  client.setQueryData(catalogKey, []);
  const resources = [
    numberRuleQueryKeys.references(),
    ['ref-selector', numberRuleQueryKeys.references(), 1],
    roleQueryKeys.dataScopeWorkspace('manager'),
    ['authorization-query', 'user', '123'],
  ];
  for (const key of resources) client.setQueryData(key, []);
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
    fingerprint: 'initial',
    requestId: expect.any(String),
    version: 1,
  });
  expect(host.textContent).toContain('已发布 V1');
  expect(client.getQueryState(billObjectKeys.lists())?.isInvalidated).toBe(true);
  expect(client.getQueryState(catalogKey)?.isInvalidated).toBe(true);
  for (const key of resources) expect(client.getQueryState(key)?.isInvalidated).toBe(true);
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

it('已有出差类型改为保存必填，回填绑定明确编码，撤销与重做同步处理声明', async () => {
  const field = {
    id: 'travelHead_tripType',
    key: 'tripType',
    name: '出差类型',
    type: 'BASIC' as const,
    column: 'trip_type',
    category: 'demo_trip_type',
  };
  detail.definition.entities[0]!.fields.push(field);
  detail.definition.layout.children![0]!.children!.push({
    id: 'tripTypeCtl',
    type: 'Field',
    fieldId: field.id,
  });
  detail.installed = structuredClone(detail.definition);
  detail.publishedVersion = 1;
  vi.mocked(billDesignApi.save).mockImplementation(async ({ definition, fills }) => ({
    ...detail,
    definition,
    fills,
    version: 1,
  }));
  await open();
  act(() => host.querySelector<HTMLElement>('.sm-bd-field')!.click());
  await command('申请变更');
  await act(async () => document.querySelector<HTMLElement>('[aria-label="保存必填"]')!.click());
  const selector = document.querySelector<HTMLElement>('[aria-label="存量空值处理"]')!;
  expect(document.querySelector('[aria-label="资料编码"]')).toBeNull();
  act(() => selector.dispatchEvent(new MouseEvent('mousedown', { bubbles: true })));
  const option = Array.from(document.querySelectorAll<HTMLElement>('.ant-select-item-option')).find(
    (item) => item.textContent === '按资料编码补齐',
  );
  act(() => option!.click());
  fill(document.querySelector<HTMLInputElement>('[aria-label="资料编码"]')!, 'BUSINESS');
  await command('应用到草稿');
  await command('撤销');
  expect(button('保存草稿').disabled).toBe(true);
  await command('重做');
  await command('保存草稿');
  expect(vi.mocked(billDesignApi.save).mock.calls[0]?.[0]).toMatchObject({
    definition: { entities: [{ fields: [{ ...field, required: true }] }] },
    fills: [{ fieldId: field.id, mode: 'CODE', value: 'BUSINESS' }],
  });
});

it('导入资料时指出错误的字段布局面板、属性和允许列数，保留当前设计', async () => {
  const device = newDefinition('demo.office', 'device', '设备', 't_demo_device', {
    structure: 'FLAT',
    scope: 'GLOBAL',
  });
  const panel = device.layout.children![0]!;
  await open();
  await chooseJsonFile(host, encodePackage(device).replace('"maxColumns": 4', '"maxColumns": 5'));
  await waitForText('字段布局面板（' + panel.id + '）的最大列数 maxColumns 只能是 1、2、3、4');
  expect(button('载入设计器', document)).toBeUndefined();
  expect(host.querySelector<HTMLInputElement>('input[aria-label="单据名称"]')!.value).toBe(
    detail.name,
  );
});

it('导入同编码设计时预告清除消失的字段回填，保留被扩容的同类型字段回填', async () => {
  const section = detail.definition.entities[0]!;
  const panel = detail.definition.layout.children![0]!;
  const subject = {
    id: 'subject',
    key: 'subject',
    column: 'subject',
    name: '事由',
    type: 'TEXT' as const,
  };
  section.fields.push(subject);
  panel.children!.push({ id: 'subjectCtl', type: 'Field', fieldId: subject.id });
  detail.installed = structuredClone(detail.definition);
  detail.publishedVersion = 1;
  section.fields[0]!.required = true;
  const imported = structuredClone(detail.definition);
  imported.entities[0]!.fields[0]!.maxLength = 500;
  section.fields.push({ id: 'memo', key: 'memo', column: 'memo', type: 'TEXT', name: '备注' });
  panel.children!.push({ id: 'memoCtl', type: 'Field', fieldId: 'memo' });
  const kept = { fieldId: 'subject', mode: 'FIXED' as const, value: '审批出差' };
  detail.fills = [kept, { fieldId: 'memo', mode: 'FIXED', value: '已报备' }];
  vi.mocked(billDesignApi.save).mockImplementation(async ({ definition, fills }) => ({
    ...detail,
    definition,
    fills,
    version: 1,
  }));
  await open();
  await chooseJsonFile(host, encodePackage(imported));
  await waitForText('保存后将清除 1 项不再适用的存量回填配置');
  expect(document.body.textContent).toContain('将保留 1 项本地存量回填配置');
  await command('载入设计器');
  await command('保存草稿');
  expect(vi.mocked(billDesignApi.save).mock.calls[0]?.[0].fills).toEqual([kept]);
});

it('历史版本合入只默认选取安全的显示变化，先预览再保存修正稿，不发布', async () => {
  detail.installed = structuredClone(detail.definition);
  detail.publishedVersion = 3;
  const objectKey = detail.objectKey;
  vi.mocked(billDesignApi.history).mockResolvedValue({
    version: 0,
    publishedVersion: 3,
    restoredFrom: [],
    releases: [
      {
        name: '旧申请',
        publishedVersion: 2,
        publisher: '发布人员',
        publishedAt: '2026-03-08 10:30:00',
        source: '本地发布',
        restoredFrom: [],
      },
    ],
  });
  vi.mocked(billDesignApi.historyPreview).mockResolvedValue({
    version: 0,
    publishedVersion: 3,
    definition: detail.definition,
    physical: [],
    changes: [
      {
        label: '备注标题',
        path: 'layout.name',
        action: 'HISTORY',
        base: '新标题',
        local: '新标题',
        incoming: '历史标题',
      },
      {
        label: '单据名称',
        path: 'name',
        action: 'CONFLICT',
        base: '出差申请',
        local: '本地修改',
        incoming: '旧申请',
      },
    ],
  });
  vi.mocked(billDesignApi.historyCandidate).mockResolvedValue(detail);
  vi.mocked(billDesignApi.restoreHistory).mockResolvedValue({ ...detail, version: 1 });
  await open();
  await openMoreItem('版本历史');
  await waitForText('生成修正稿');
  await command('生成修正稿');
  await waitForText('历史标题');
  expect(document.body.textContent).toContain('本地有修改');
  expect(button('保存修正稿', document)).toBeUndefined();
  await command('预览修正稿');
  await waitForText('保存修正稿');
  expect(billDesignApi.restoreHistory).not.toHaveBeenCalled();
  await command('保存修正稿');
  const expected = {
    objectKey,
    version: 0,
    publishedVersion: 3,
    sourceVersion: 2,
    paths: ['layout.name'],
  };
  expect(vi.mocked(billDesignApi.historyCandidate).mock.calls[0]?.[0]).toEqual(expected);
  expect(vi.mocked(billDesignApi.restoreHistory).mock.calls[0]?.[0]).toEqual(expected);
  expect(billDesignApi.publish).not.toHaveBeenCalled();
});

it('发布记录区分回滚和未执行，完整请求号可查最近 30 条以外的结果', async () => {
  const requestId = 'ffa49b1a-fcdf-44fe-a361-542f15488d75';
  const recent = {
    objectKey: detail.objectKey,
    requestId: '9dd2d28b-f8cd-4579-b7c8-b1a793befce5',
    previousVersion: 3,
    publishedVersion: 3,
    message: '版本不一致',
  };
  vi.mocked(billDesignApi.receipts).mockResolvedValue([{ ...recent, status: 'REJECTED' }]);
  vi.mocked(billDesignApi.receipt).mockResolvedValue({
    ...recent,
    requestId,
    status: 'ROLLED_BACK',
    message: '执行失败，已撤销本次变更',
  });
  await open();
  await openMoreItem('发布记录');
  await waitForText('未执行');
  const input = document.querySelector<HTMLInputElement>('[aria-label="搜索请求号"]')!;
  fill(input, requestId.slice(0, 8));
  expect(billDesignApi.receipt).not.toHaveBeenCalled();
  fill(input, requestId);
  await waitForText('已回滚');
  expect(document.body.textContent).not.toContain('版本不一致');
  expect(vi.mocked(billDesignApi.receipt).mock.calls[0]![0]).toEqual({
    objectKey: detail.objectKey,
    requestId,
  });
});

it('保存前失去回填授权时不发送已有的回填值', async () => {
  detail.fills = [{ fieldId: 'dest', mode: 'FIXED', value: '北京' }];
  vi.mocked(billDesignApi.save).mockResolvedValue({ ...detail, version: 1 });
  await open();
  const permissions = billDesignAccess.permissions;
  await act(async () => {
    client.setQueryData(
      ['current-user-permissions', billDesignAccess.prefix],
      [permissions.list, permissions.detail, permissions.catalog, permissions.save],
    );
    await tick();
  });
  fill(host.querySelector<HTMLInputElement>('input[aria-label="单据名称"]')!, '差旅申请');
  await command('保存草稿');
  expect(billDesignApi.save).toHaveBeenCalledOnce();
  expect(vi.mocked(billDesignApi.save).mock.calls[0]![0].fills).toBeUndefined();
});

it('发布锁冲突且未产生回执时明确提示未执行，重新预检后才可再发', async () => {
  vi.mocked(billDesignApi.evolution).mockResolvedValue({
    changes: ['修改名称'],
    steps: [],
    issues: [],
    fills: [],
    fingerprint: 'stable',
  });
  vi.mocked(billDesignApi.publish).mockRejectedValue(
    new ApiError({ source: 'API', apiCode: 100409, message: '正在发布，请稍后重试' }),
  );
  vi.mocked(billDesignApi.receipt).mockResolvedValue(null);
  await open();
  await command('预检发布');
  await waitForText('修改名称');
  await command('发布');
  await waitForText('本次发布未执行');
  expect(button('重试原请求', document)).toBeUndefined();
  expect(button('发布', document).disabled).toBe(true);
  await command('重新预检');
  await vi.waitFor(async () => {
    await act(tick);
    expect(button('发布', document).disabled).toBe(false);
  });
  expect(billDesignApi.evolution).toHaveBeenCalledTimes(2);
});

it('原请求重试成功时重新读取最新草稿，不回写重放的旧版内容', async () => {
  vi.mocked(billDesignApi.evolution).mockResolvedValue({
    changes: ['修改标题'],
    steps: [],
    issues: [],
    fills: [],
    fingerprint: 'unchanged',
  });
  const publish = vi
    .mocked(billDesignApi.publish)
    .mockRejectedValueOnce(new ApiError({ source: 'TIMEOUT', message: '响应超时' }))
    .mockRejectedValueOnce(new ApiError({ source: 'API', apiCode: 100409, message: '请求锁冲突' }))
    .mockResolvedValue({ ...detail, version: 1, publishedVersion: 1 });
  vi.mocked(billDesignApi.receipt).mockResolvedValue(null);
  await open();
  await command('预检发布');
  await waitForText('修改标题');
  await command('发布');
  await waitForText('未取得执行结果');
  await command('重试原请求');
  await vi.waitFor(async () => {
    await act(tick);
    expect(billDesignApi.receipt).toHaveBeenCalledTimes(2);
    expect(button('核对回执', document).disabled).toBe(false);
  });
  expect(document.body.textContent).not.toContain('本次发布未执行');
  const fresh = {
    ...detail,
    definition: { ...detail.definition, name: '差旅申请（已修订）' },
    version: 2,
    publishedVersion: 1,
  };
  vi.mocked(billDesignApi.detail).mockResolvedValue(fresh);
  await command('重试原请求');
  await waitForText('已发布 V1');
  expect(publish.mock.calls[0]![0]).toEqual(publish.mock.calls[1]![0]);
  expect(publish.mock.calls[0]![0]).toEqual(publish.mock.calls[2]![0]);
  expect(host.querySelector<HTMLInputElement>('input[aria-label="单据名称"]')!.value).toBe(
    fresh.definition.name,
  );
  expect(client.getQueryData(billDesignKeys.detail(detail.objectKey))).toEqual(fresh);
});

it('存量回填须核对计划，响应丢失先按原请求查询回执，已提交不重复执行', async () => {
  vi.mocked(billDesignApi.evolution).mockResolvedValue({
    changes: ['补齐出差类型'],
    issues: [],
    fills: [],
    fingerprint: 'frozen-data',
    steps: [
      {
        sectionId: 'head',
        fieldId: 'travelHead_tripType',
        name: '出差类型',
        key: 'tripType',
        column: 'trip_type',
        tableName: 't_demo_travel',
        before: null,
        after: '必填',
        description: '仅处理暂存单',
        kind: 'BACKFILL',
        affected: 36,
        passed: 36,
        samples: [],
      },
    ],
  });
  vi.mocked(billDesignApi.publish).mockRejectedValue(new Error('连接中断'));
  vi.mocked(billDesignApi.receipt).mockImplementation(async (request) => ({
    ...request,
    status: 'COMMITTED',
    previousVersion: 1,
    publishedVersion: 2,
    message: '已发布',
  }));
  await open();
  await command('预检发布');
  await waitForText('仅处理暂存单');
  expect(button('发布', document).disabled).toBe(true);
  await act(async () =>
    document.querySelector<HTMLElement>('.ant-modal input[type="checkbox"]')!.click(),
  );
  await command('发布');
  const request = vi.mocked(billDesignApi.publish).mock.calls[0]![0];
  expect(request.fingerprint).toBe('frozen-data');
  expect(vi.mocked(billDesignApi.receipt).mock.calls[0]?.[0]).toEqual({
    objectKey: detail.objectKey,
    requestId: request.requestId,
  });
  expect(billDesignApi.publish).toHaveBeenCalledOnce();
  expect(billDesignApi.detail).toHaveBeenCalledTimes(2);
});

it('开发工作台定位同一对象时保留修改，取消切换后不重播请求', async () => {
  const request = { objectKey: detail.objectKey, view: 'entity', revision: '1' };
  render(request);
  await act(async () => {
    await tick();
  });
  expect(host.querySelector('input[placeholder="搜索实体"]')).toBeTruthy();
  const name = host.querySelector<HTMLInputElement>('input[aria-label="单据名称"]')!;
  fill(name, '差旅申请（草稿）');
  render({ ...request, revision: '2', view: 'list' });
  expect(host.querySelector('.sm-bd-list-canvas')).toBeTruthy();
  render({ ...request, revision: '3', view: 'form' });
  expect(name.value).toBe('差旅申请（草稿）');
  const change = { objectKey: 'demo.office.expense', revision: '4' };
  render(change);
  expect(document.body.textContent).toContain('放弃当前修改');
  await act(async () => button('取消', document.body).click());
  render(change, false);
  render(change);
  expect(document.body.textContent).not.toContain('放弃当前修改');
  expect(name.value).toBe('差旅申请（草稿）');
  expect(button('撤销').disabled).toBe(false);
  expect(billDesignApi.detail).toHaveBeenCalledTimes(1);
});

it('保留设计器草稿时，工作台定位新启用的应用须等待目录刷新', async () => {
  await open();
  const draftName = () => host.querySelector<HTMLInputElement>('input[aria-label="单据名称"]')!;
  fill(draftName(), '差旅申请（草稿）');
  render(undefined, false);
  await client.invalidateQueries({ queryKey: billDesignKeys.catalog(), refetchType: 'none' });
  let finish!: () => void;
  const pending = new Promise<void>((resolve) => {
    finish = resolve;
  });
  vi.mocked(billDesignApi.catalog).mockImplementationOnce(async () => {
    await pending;
    return {
      apps: [
        { domain: 'demo', app: 'office', name: '办公' },
        { domain: 'demo', app: 'finance', name: '财务' },
      ],
      plugins: [],
    };
  });
  const request = { intent: 'new', application: 'demo.finance', revision: '1' };
  render(request);
  expect(billDesignApi.catalog).toHaveBeenCalledOnce();
  expect(document.querySelector('[role="dialog"]')).toBeNull();
  await act(async () => {
    finish();
    await client.refetchQueries({ queryKey: billDesignKeys.catalog() }, { cancelRefetch: false });
    await tick();
  });
  const dialog = document.querySelector('[role="dialog"]')!;
  expect(dialog.textContent).toContain('财务 · demo.finance');
  act(() => button('取消', dialog).click());
  render(request, false);
  render(request);
  expect(document.querySelector('[role="dialog"]')).toBeNull();
  expect(draftName().value).toBe('差旅申请（草稿）');
  expect(button('撤销').disabled).toBe(false);
});

it('工作台新建基础资料锁定应用和种类，选择视图与维护列表相互独立', async () => {
  render({ intent: 'new', objectKind: 'MASTER_DATA', application: 'demo.office', revision: '1' });
  await act(tick);
  const dialog = document.querySelector('[role="dialog"]')!;
  expect(dialog.textContent).toContain('新建基础资料');
  expect(dialog.textContent).toContain('办公 · demo.office');
  expect(dialog.textContent).not.toContain('对象类型');
  fill(dialog.querySelector('input[aria-label="基础资料名称"]')!, '项目');
  fill(dialog.querySelector('input[aria-label="基础资料编码"]')!, 'project');
  act(() => button('开始设计', dialog).click());
  expect(host.textContent).toContain('使用状态');
  expect(host.textContent).not.toContain('业务日期');
  const findView = (text: string) =>
    [...host.querySelectorAll('label')].find((element) => element.textContent === text)!;
  act(() => findView('选择').click());
  const canvas = host.querySelector('[aria-label="选择界面"]')!;
  expect(canvas.textContent).toContain('名称');
  expect(canvas.textContent).toContain('编码');
  expect(canvas.textContent).not.toContain('使用状态');
  act(() => findView('列表').click());
  expect(host.querySelector('.sm-bd-list-canvas')?.textContent).toContain('使用状态');
});

it('等待工作台应用目录时主动从本页新建，后到的定位不能覆盖本地表单', async () => {
  await client.invalidateQueries({ queryKey: billDesignKeys.catalog(), refetchType: 'none' });
  let finish!: () => void;
  const pending = new Promise<void>((resolve) => {
    finish = resolve;
  });
  vi.mocked(billDesignApi.catalog).mockImplementationOnce(async () => {
    await pending;
    return { apps: [{ domain: 'demo', app: 'office', name: '办公' }], plugins: [] };
  });
  render({ intent: 'new', application: 'demo.office', revision: '1' });
  expect(billDesignApi.catalog).toHaveBeenCalledOnce();
  act(() => button('新建业务对象').click());
  const dialog = () => document.querySelector('[role="dialog"]')!;
  fill(dialog().querySelector<HTMLInputElement>('input[aria-label="单据名称"]')!, '差旅报销');
  await act(async () => {
    finish();
    await client.refetchQueries({ queryKey: billDesignKeys.catalog() }, { cancelRefetch: false });
    await tick();
  });
  expect(dialog().querySelector<HTMLInputElement>('input[aria-label="单据名称"]')!.value).toBe(
    '差旅报销',
  );
  expect(dialog().querySelector<HTMLInputElement>('[role="combobox"]')!.disabled).toBe(false);
});

it('工作台预填应用，归组标识只用于首次保存，不写入单据定义', async () => {
  const workspaceGroupId = '9007199254740993';
  render({ intent: 'new', application: 'demo.office', workspaceGroupId, revision: '1' });
  const modal = document.querySelector('[role="dialog"]')!;
  expect(modal.textContent).toContain('办公');
  fill(modal.querySelector<HTMLInputElement>('input[aria-label="单据名称"]')!, '差旅报销');
  fill(modal.querySelector<HTMLInputElement>('input[aria-label="单据编码"]')!, 'expense');
  act(() => button('开始设计', modal).click());
  vi.mocked(billDesignApi.save).mockImplementation(async ({ definition }) => ({
    ...detail,
    definition,
    name: definition.name,
    objectKey: definition.objectKey,
  }));
  await act(async () => {
    button('保存草稿').click();
    await tick();
  });
  const payload = vi.mocked(billDesignApi.save).mock.calls[0]?.[0];
  expect(payload).toMatchObject({
    workspaceGroupId,
    definition: { objectKey: 'demo.office.expense' },
  });
  expect(payload?.definition).not.toHaveProperty('workspaceGroupId');
  fill(host.querySelector<HTMLInputElement>('input[aria-label="单据名称"]')!, '差旅报销单');
  await act(async () => {
    button('保存草稿').click();
    await tick();
  });
  expect(vi.mocked(billDesignApi.save).mock.calls[1]?.[0].version).toBe(0);
  expect(vi.mocked(billDesignApi.save).mock.calls[1]?.[0].workspaceGroupId).toBeUndefined();
});

it('原分组被删除后保留单据草稿，允许取消归组再保存，不会自动重试', async () => {
  const workspaceGroupId = '9007199254740993';
  render({
    intent: 'new',
    application: 'demo.office',
    workspaceGroupId,
    workspaceGroupName: '差旅',
    revision: '1',
  });
  const modal = document.querySelector('[role="dialog"]')!;
  fill(modal.querySelector<HTMLInputElement>('input[aria-label="单据名称"]')!, '差旅报销');
  fill(modal.querySelector<HTMLInputElement>('input[aria-label="单据编码"]')!, 'expense');
  act(() => button('开始设计', modal).click());
  const choice = () => host.querySelector<HTMLInputElement>('input[aria-label="归入所选分组"]');
  expect(choice()?.checked).toBe(true);
  expect(host.textContent).toContain('归入“差旅”');
  const save = vi
    .mocked(billDesignApi.save)
    .mockRejectedValueOnce(new Error('分组已删除'))
    .mockImplementationOnce(async ({ definition }) => ({
      ...detail,
      definition,
      name: definition.name,
      objectKey: definition.objectKey,
    }));
  await act(async () => {
    button('保存草稿').click();
    await tick();
  });
  expect(save).toHaveBeenCalledTimes(1);
  expect(save.mock.calls[0]![0].workspaceGroupId).toBe(workspaceGroupId);
  expect(choice()?.checked).toBe(true);
  act(() => choice()!.click());
  expect(choice()?.checked).toBe(false);
  await act(async () => {
    button('保存草稿').click();
    await tick();
  });
  expect(save.mock.calls[1]![0].workspaceGroupId).toBeUndefined();
  expect(save.mock.calls[1]![0].definition).toEqual(save.mock.calls[0]![0].definition);
  expect(choice()).toBeNull();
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

it('从字段动作配置操作校验，整个规则编辑仅占用一次撤销', async () => {
  await open();
  act(() => host.querySelector<HTMLElement>('.sm-bd-block')!.click());
  act(() => button('文本').click());
  const panel = host.querySelector('[aria-label="属性设置"]')!;
  act(() =>
    Array.from(panel.querySelectorAll<HTMLElement>('[role="tab"]'))
      .find((item) => item.textContent === '动作')!
      .click(),
  );
  await act(async () => {
    button('新增业务规则', panel).click();
    await tick();
  });
  const dialog = document.querySelector('[role="dialog"]')!;
  fill(dialog.querySelector<HTMLInputElement>('input[aria-label="规则名称"]')!, '请填写项目');
  fill(dialog.querySelector<HTMLInputElement>('input[aria-label="提示信息"]')!, '项目不能留空');
  act(() => button('新增条件', dialog).click());
  await act(async () => {
    button('确定', dialog).click();
    await tick();
  });
  expect(panel.textContent).toContain('请填写项目');
  act(() => button('撤销').click());
  expect(panel.textContent).not.toContain('请填写项目');
  act(() => button('重做').click());
  expect(panel.textContent).toContain('请填写项目');
});
