// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { act, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { OperationType } from '@/domain/common/page/types';
import { getRegisteredPage } from '@/domain/common/registry/componentRegistry';
import { useUserStore } from '@/stores/user';
import { useWorkbenchStore } from '@/stores/workbench';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { appInfo, resetWorkbench } from '@/test/workbenchFixture';
import { billApi } from './api';
import { billQueryKeys } from './queryKeys';
import type { BillDefinition, BillRecord, PublishedBill } from './types';
import BillEditPage from './BillEditPage';
import BillListPage from './BillListPage';
import BillPreview from './BillPreview';

vi.mock('./api', () => ({
  billApi: {
    definition: vi.fn(),
    listPage: vi.fn(),
    detail: vi.fn(),
    save: vi.fn(),
    submit: vi.fn(),
    referenceOptions: vi.fn(),
  },
}));
const feedback = vi.hoisted(() => ({ success: vi.fn(), warning: vi.fn(), fromError: vi.fn() }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => feedback,
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));

const page = { objectKey: 'demo.office.travel_request', name: '出差申请' };
const listKey = 'demo/office/travel_request';
const editKey = listKey + '/edit';
const definition: BillDefinition = {
  ...page,
  entities: [
    {
      id: 'header',
      key: 'head',
      name: '单头',
      fields: [
        { id: 'subject', key: 'subject', name: '主题', type: 'TEXT', required: true },
        { id: 'reason', key: 'reason', name: '事由', type: 'TEXT' },
        { id: 'applicant', key: 'applicant', name: '申请人', type: 'USER' },
        { id: 'flight', key: 'flight', name: '乘机', type: 'BOOLEAN' },
      ],
    },
    {
      id: 'entries',
      key: 'items',
      name: '行程',
      fields: [
        { id: 'line', key: 'subject', name: '事项', type: 'TEXT', required: true },
        { id: 'cost', key: 'cost', name: '费用', type: 'DECIMAL', precision: 18, scale: 2 },
        { id: 'count', key: 'count', name: '数量', type: 'INTEGER' },
      ],
    },
  ],
  layout: {
    id: 'root',
    type: 'Flex',
    children: [
      {
        id: 'panel',
        type: 'FieldPanel',
        children: ['subject', 'reason', 'applicant', 'flight'].map((fieldId) => ({
          id: fieldId + 'Ctl',
          fieldId,
          type: 'Field',
        })),
      },
      {
        id: 'table',
        type: 'EntryTable',
        entityId: 'entries',
        children: ['line', 'cost', 'count'].map((fieldId) => ({
          id: fieldId + 'Ctl',
          fieldId,
          type: 'Field',
        })),
      },
    ],
  },
  listFields: ['subject', 'applicant', 'flight'],
  operations: ['save', 'submit', 'delete'],
  plugins: [
    {
      id: 'fill',
      key: 'copyEmpty',
      enabled: true,
      event: 'form.change',
      bindings: { source: 'subject', target: 'reason' },
    },
  ],
};
const revision = { objectKey: page.objectKey, publishedVersion: 4 };
const published: PublishedBill = {
  publishedVersion: revision.publishedVersion,
  orgId: 'org',
  definition,
  permissions: ['listPage', 'detail', 'save', 'submit', 'delete'],
};
const detail: BillRecord = {
  id: 'request',
  version: 3,
  number: 'REQ-1',
  billStatus: 'A',
  bizDate: '2026-10-23',
  values: { subject: '广州', reason: '开会', applicant: 'visitor', flight: false },
  labels: { applicant: '张三' },
  entries: {
    items: [
      {
        id: 'row-1',
        values: { subject: '高铁', cost: '9999999999999999.99', count: '9223372036854775807' },
      },
      { id: 'row-2', values: { subject: '住宿', cost: '0.00', count: null } },
    ],
  },
};
let container: HTMLElement;
let root: Root;
let client: QueryClient;
const currentTab = () => useWorkbenchStore.getState().workspaces.office!.contentTabs.at(-1)!;
const cacheDefinition = (value: PublishedBill) =>
  client.setQueryData(billQueryKeys.definition(page.objectKey), value);

beforeEach(() => {
  installJsdomBrowserStubs();
  resetWorkbench();
  useWorkbenchStore
    .getState()
    .initWorkspace('office', { ...appInfo('office'), domainNumber: 'demo' });
  useUserStore.getState().setUserInfo({
    id: 'test',
    currentOrgId: 'org',
    username: 'test',
    name: '测试',
    themeColor: '',
    assignments: [],
    administrator: false,
    avatar: '',
  });
  vi.clearAllMocks();
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  cacheDefinition(published);
  client.setQueryData(billQueryKeys.detail(revision, detail.id), detail);
  vi.mocked(billApi.save).mockResolvedValue(detail.id);
  vi.mocked(billApi.submit).mockResolvedValue(detail.id);
  vi.mocked(billApi.detail).mockResolvedValue(detail);
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
});
afterEach(async () => {
  await act(async () => root.unmount());
  container.remove();
  client.clear();
  useUserStore.getState().clearUser();
  resetWorkbench();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});
async function render(view: ReactNode) {
  await act(async () =>
    root.render(
      <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
        <QueryClientProvider client={client}>{view}</QueryClientProvider>
      </ConfigProvider>,
    ),
  );
}
async function renderEditor(mode: OperationType) {
  const store = useWorkbenchStore.getState();
  if (mode === OperationType.ADDNEW) store.openAddNewTab('office', editKey, undefined, page);
  else store.openBillTab('office', editKey, detail.id, mode, undefined, page);
  const tab = currentTab();
  await render(
    <BillEditPage
      active
      appNumber="office"
      componentKey={editKey}
      title={tab.label}
      tabKey={tab.key}
      operationType={tab.operationType}
      billId={tab.billId}
    />,
  );
}
const input = (suffix: string) =>
  container.querySelector<HTMLInputElement>('input[id$="_' + suffix + '"]')!;
async function fill(suffix: string, value: string) {
  await act(async () => {
    const element = input(suffix);
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(element, value);
    element.dispatchEvent(new Event('input', { bubbles: true }));
  });
}
function button(text: string) {
  return [...container.querySelectorAll('button')].find(
    (element) => element.textContent?.replace(/\s/g, '') === text,
  );
}
async function click(text: string) {
  await act(async () => button(text)!.click());
}

it('新增时只带出空字段，保存时携带组织、完整字段与空集合，真实页签仍使用原单据注册', async () => {
  await renderEditor(OperationType.ADDNEW);
  await fill('values_subject', '首次出差');
  expect(input('values_reason').value).toBe('首次出差');
  await fill('values_subject', '第二次出差');
  await click('保存');
  expect(billApi.save).toHaveBeenCalledWith({
    ...revision,
    expectedOrgId: 'org',
    bizDate: expect.any(String),
    values: { subject: '第二次出差', reason: '首次出差', applicant: null, flight: null },
    entries: { items: [] },
  });
  expect(currentTab()).toMatchObject({
    publishedBill: page,
    billId: detail.id,
    operationType: OperationType.EDIT,
  });
  expect(getRegisteredPage(editKey, currentTab().publishedBill)?.pageType).toBe('EDIT');
  expect(getRegisteredPage(editKey)).toBeUndefined();
});

it('文本校验与保存共用空值语义，历史不换行空格保留，可选空白不触发最短长度', async () => {
  const model = structuredClone(definition);
  model.plugins = [];
  model.entities[0]!.fields[0]!.rules = { readOnly: true };
  model.entities[0]!.fields[1]!.rules = { minLength: 5 };
  cacheDefinition({ ...published, definition: model });
  client.setQueryData(billQueryKeys.detail(revision, detail.id), {
    ...detail,
    values: { ...detail.values, subject: '\u00a0' },
  });
  await renderEditor(OperationType.EDIT);
  await fill('values_reason', '  ');
  await click('保存');
  expect(billApi.save).toHaveBeenCalledWith(
    expect.objectContaining({
      values: expect.objectContaining({ subject: '\u00a0', reason: null }),
    }),
  );
});

it.each(['USER', 'BASIC', 'ORG'] as const)('%s 引用按需加载，选择后保存实际 ID', async (type) => {
  const model = structuredClone(definition);
  const field = model.entities[0]!.fields[2]!;
  field.type = type;
  if (type === 'BASIC') field.category = 'travel';
  cacheDefinition({ ...published, definition: model });
  const item = { id: '9223372036854775806', number: 'ABC', name: '示例选项', namePath: '示例选项' };
  vi.mocked(billApi.referenceOptions).mockResolvedValue({
    pageNum: 1,
    pageSize: 20,
    records: [item],
    total: 1,
  });
  await renderEditor(OperationType.ADDNEW);
  await fill('values_subject', '填写引用');
  expect(billApi.referenceOptions).not.toHaveBeenCalled();
  await act(async () =>
    container.querySelector<HTMLElement>('button[aria-label="选择申请人"]')!.click(),
  );
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(billApi.referenceOptions).toHaveBeenCalledWith(
    revision,
    'applicant',
    expect.objectContaining({ pageNum: 1, pageSize: 20 }),
  );
  const row = [...document.querySelectorAll('tr')].find((element) =>
    element.textContent?.includes('示例选项'),
  );
  await act(async () => {
    row!.dispatchEvent(new MouseEvent('dblclick', { bubbles: true }));
  });
  expect(input('values_applicant').value).toBe('示例选项');
  await click('保存');
  expect(billApi.save).toHaveBeenCalledWith(
    expect.objectContaining({ values: expect.objectContaining({ applicant: item.id }) }),
  );
});

it('按稳定分录 ID 保存重排结果，引用回显名称而只交 ID，布尔假值和完整数值精度均保留', async () => {
  await renderEditor(OperationType.EDIT);
  expect(input('values_applicant').value).toBe('张三');
  await act(async () => input('items_0_values_subject').click());
  await click('下移');
  expect(input('items_1_values_subject').value).toBe('高铁');
  await click('提交');
  expect(billApi.submit).toHaveBeenCalledWith({
    ...revision,
    id: detail.id,
    version: 3,
    bizDate: detail.bizDate,
    expectedOrgId: 'org',
    values: detail.values,
    entries: { items: [...detail.entries.items!].reverse() },
  });
  expect(currentTab()).toMatchObject({
    publishedBill: page,
    billId: detail.id,
    operationType: OperationType.VIEW,
  });
});

it('复制、排序和删除不触发值改变，修改事项只清空本行费用', async () => {
  const model = structuredClone(definition);
  model.plugins.push({
    id: 'clearCost',
    key: 'clearValue',
    enabled: true,
    event: 'form.change',
    triggerId: 'line',
    bindings: { target: 'cost' },
  });
  cacheDefinition({ ...published, definition: model });
  await renderEditor(OperationType.EDIT);
  await act(async () => input('items_0_values_subject').click());
  await click('复制');
  expect(input('items_1_values_cost').value).toBe('9999999999999999.99');
  await click('下移');
  await click('删除');
  expect(input('items_0_values_cost').value).toBe('9999999999999999.99');
  await fill('items_1_values_subject', '用餐');
  expect(input('items_1_values_cost').value).toBe('');
  expect(input('items_0_values_cost').value).toBe('9999999999999999.99');
});

function conditionalAmount() {
  const configured = structuredClone(definition);
  const head = configured.entities[0]!;
  head.fields.push({
    id: 'total',
    key: 'total',
    name: '合计',
    type: 'DECIMAL',
    precision: 18,
    scale: 2,
    rules: { sumFieldId: 'cost' },
  });
  configured.layout.children![0]!.children!.push({ type: 'Field', id: 'sumCtl', fieldId: 'total' });
  configured.entities[1]!.fields[1]!.rules = {
    visibleWhen: { fieldId: 'line', operator: 'EQ', value: '高铁' },
  };
  return configured;
}

it('编辑旧暂存单时先重算新版合计，未触碰明细也能通过提交必填', async () => {
  const configured = conditionalAmount();
  configured.entities[0]!.fields.at(-1)!.rules!.submitRequired = true;
  cacheDefinition({ ...published, definition: configured });
  await renderEditor(OperationType.EDIT);
  expect(input('values_total').value).toBe('9999999999999999.99');
  await fill('values_reason', '补充说明');
  await click('提交');
  expect(feedback.warning).not.toHaveBeenCalled();
  expect(vi.mocked(billApi.submit).mock.calls[0]![0].values.total).toBe('9999999999999999.99');
});

it('已提交的只读单据保留历史金额，不按新合计来源改写', async () => {
  cacheDefinition({ ...published, definition: conditionalAmount() });
  client.setQueryData(billQueryKeys.detail(revision, detail.id), {
    ...detail,
    billStatus: 'B',
    values: { ...detail.values, total: '30.50' },
  });
  await renderEditor(OperationType.VIEW);
  expect(Number(input('values_total').value)).toBe(30.5);
});

it('新行金额隐藏后，表单合计、提交命令均使用新行初值', async () => {
  const configured = conditionalAmount();
  configured.entities[1]!.fields[1]!.scale = 4;
  cacheDefinition({ ...published, definition: configured });
  await renderEditor(OperationType.ADDNEW);
  await fill('values_subject', '申请');
  await click('新增');
  await fill('items_0_values_subject', '高铁');
  await fill('items_0_values_cost', '199.50');
  expect(input('values_total').value).toMatch(/^199\.50?$/);
  await fill('items_0_values_subject', '住宿');
  expect(input('values_total').value).toMatch(/^0(\.00?)?$/);
  await click('提交');
  const request = vi.mocked(billApi.submit).mock.calls[0]![0];
  expect(request.entries.items![0]!.values.cost).toBeNull();
  expect(request.values.total).toBe('0.00');
});

it('已保存分录重排后，隐藏和重新显示仍取本行原值，显式清空才删除原金额', async () => {
  const configured = conditionalAmount();
  configured.plugins.push({
    id: 'clearCost',
    key: 'clearValue',
    event: 'form.change',
    enabled: true,
    triggerId: 'count',
    bindings: { target: 'cost' },
  });
  cacheDefinition({ ...published, definition: configured });
  await renderEditor(OperationType.EDIT);
  await act(async () => input('items_0_values_subject').click());
  await click('下移');
  await fill('items_1_values_cost', '21');
  await fill('items_1_values_subject', '住宿');
  expect(input('values_total').value).toBe('9999999999999999.99');
  await fill('items_1_values_subject', '高铁');
  expect(input('items_1_values_cost').value).toBe('9999999999999999.99');
  await fill('items_1_values_subject', '住宿');
  await fill('items_1_values_count', '3');
  expect(input('values_total').value).toMatch(/^0(\.00?)?$/);
  await click('保存');
  expect(vi.mocked(billApi.save).mock.calls[0]![0].entries.items![1]).toMatchObject({
    id: 'row-1',
    values: { cost: null },
  });
});

it('新增分录的必填校验能定位当前行，移除后可保存', async () => {
  await renderEditor(OperationType.ADDNEW);
  await fill('values_subject', '北京');
  await click('新增');
  await click('保存');
  expect(feedback.warning).toHaveBeenCalledWith('第 1 行事项不能为空');
  expect(billApi.save).not.toHaveBeenCalled();
  await act(async () => input('items_0_values_subject').click());
  await click('删除');
  await click('保存');
  expect(billApi.save).toHaveBeenCalledWith(expect.objectContaining({ entries: { items: [] } }));
});

it('设计重新发布时保留旧版未保存的输入并禁止按新结构写入', async () => {
  await renderEditor(OperationType.ADDNEW);
  await fill('values_subject', '草稿');
  await act(async () => {
    cacheDefinition({ ...published, publishedVersion: 5 });
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(container.textContent).toContain('单据定义已有新版本');
  expect(input('values_subject').value).toBe('草稿');
  expect(button('保存')).toBeUndefined();
  expect(button('提交')).toBeUndefined();
});

it('当前窗口组织与定义组织不一致时阻断新增', async () => {
  cacheDefinition({ ...published, orgId: 'other' });
  await renderEditor(OperationType.ADDNEW);
  expect(container.textContent).toContain('当前组织已变化');
  expect(container.querySelector('.sm-edit-body')?.hasAttribute('inert')).toBe(true);
});

it('列表权限限制写操作，编码点击按当前单据打开只读详情', async () => {
  cacheDefinition({ ...published, permissions: ['listPage', 'detail', 'submit'] });
  vi.mocked(billApi.listPage).mockResolvedValue({
    records: [detail],
    total: 1,
    pageNum: 1,
    pageSize: 20,
  });
  await render(
    <BillListPage
      appNumber="office"
      componentKey={listKey}
      active
      title={page.name}
      tabKey="list"
    />,
  );
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(container.textContent).toContain('张三');
  expect(button('新增')).toBeUndefined();
  expect(button('删除')).toBeUndefined();
  await click('REQ-1');
  expect(currentTab()).toMatchObject({
    publishedBill: page,
    componentKey: editKey,
    billId: detail.id,
    operationType: OperationType.VIEW,
  });
});

it('设计预览共用表单和列表列，切换模式无需请求运行时接口', async () => {
  await render(<BillPreview definition={definition} />);
  await fill('values_subject', '预览主题');
  expect(input('values_reason').value).toBe('预览主题');
  await click('校验表单');
  expect(feedback.success).toHaveBeenCalledWith('表单校验通过');
  const switchMode = async (index: number) =>
    act(async () =>
      container.querySelectorAll<HTMLInputElement>('input[type="radio"]')[index]!.click(),
    );
  await switchMode(1);
  expect(input('values_subject').value).toBe('预览主题');
  expect(input('values_subject').disabled).toBe(false);
  await switchMode(2);
  expect(input('values_subject').value).toBe('预览主题');
  expect(input('values_subject').disabled).toBe(true);
  await switchMode(3);
  expect(container.textContent).toContain('预览主题');
  expect(container.textContent).toContain('PREVIEW-001');
  await click('载入示例');
  await switchMode(3);
  expect(container.textContent).toContain('示例申请人');
  for (const method of Object.values(billApi)) expect(method).not.toHaveBeenCalled();
});

it('已启用但未安装的编辑界面插件在预览和编辑页显示错误，不允许校验通过或写入', async () => {
  const missing = { ...definition, plugins: [{ ...definition.plugins[0]!, key: 'uninstalled' }] };
  await render(<BillPreview definition={missing} />);
  expect(container.textContent).toContain('编辑界面插件“uninstalled”未部署');
  expect(button('校验表单')?.disabled).toBe(true);
  cacheDefinition({ ...published, definition: missing });
  await renderEditor(OperationType.ADDNEW);
  expect(container.textContent).toContain('编辑界面插件“uninstalled”未部署');
  expect(button('保存')?.disabled).toBe(true);
  expect(button('提交')?.disabled).toBe(true);
  expect(billApi.save).not.toHaveBeenCalled();
});

it('无整单绑定的单据仍然正常保存，服务插件和已停用插件不要求安装前端处理器', async () => {
  cacheDefinition({
    ...published,
    definition: {
      ...definition,
      plugins: [
        { ...definition.plugins[0]!, key: 'uninstalled', enabled: false },
        { ...definition.plugins[0]!, id: 'validate', key: 'serverOnly', event: 'save.validate' },
      ],
    },
  });
  await renderEditor(OperationType.ADDNEW);
  await fill('values_subject', '正常录入');
  expect(input('values_reason').value).toBe('');
  await click('保存');
  expect(billApi.save).toHaveBeenCalledOnce();
});

it('默认折叠的卡片注册字段，保存校验失败后展开到对应区域', async () => {
  const changed = structuredClone(definition);
  changed.layout.children = [
    {
      id: 'request-card',
      type: 'Card',
      title: '申请信息',
      defaultCollapsed: true,
      children: changed.layout.children,
    },
  ];
  cacheDefinition({ ...published, definition: changed });
  await renderEditor(OperationType.ADDNEW);
  const card = container.querySelector('[data-edit-section="card-request-card"]')!;
  expect(card.querySelector('[aria-expanded="false"]')).not.toBeNull();
  expect(input('values_subject')).toBeTruthy();
  await click('保存');
  expect(feedback.warning).toHaveBeenCalledWith('主题不能为空');
  expect(card.querySelector('[aria-expanded="true"]')).not.toBeNull();
  expect(billApi.save).not.toHaveBeenCalled();
});

it('多选分录按原有顺序复制，保留业务值且不携带已保存行的主键', async () => {
  await renderEditor(OperationType.EDIT);
  const selectAll = container.querySelector<HTMLInputElement>('thead input[type="checkbox"]')!;
  await act(async () => selectAll.click());
  await click('复制');
  expect(input('items_2_values_subject').value).toBe('高铁');
  expect(input('items_3_values_subject').value).toBe('住宿');
  await click('保存');
  const rows = vi.mocked(billApi.save).mock.calls[0]![0].entries.items!;
  expect(rows.map((row) => row.id)).toEqual(['row-1', 'row-2', undefined, undefined]);
  expect(rows.map((row) => row.values)).toEqual(
    [...detail.entries.items!, ...detail.entries.items!].map((row) => row.values),
  );
});
