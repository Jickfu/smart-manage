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
import { billPushKeys, invalidateRelatedBills } from '../billConversion/runtime/queryKeys';
import { appInfo, resetWorkbench } from '@/test/workbenchFixture';
import { billApi } from './api';
import { createBillFormRules } from './billFormRules';
import { billQueryKeys } from './queryKeys';
import { createReferenceResolver } from './referenceResolution';
import type { BillDefinition, BillRecord, PublishedBill } from './types';
import BillEditPage from './BillEditPage';
import BillApprovalView from './BillApprovalView';
import BillListPage from './BillListPage';
import BillPreview from './BillPreview';

vi.mock('./api', () => ({
  billApi: {
    definition: vi.fn(),
    listPage: vi.fn(),
    detail: vi.fn(),
    save: vi.fn(),
    submit: vi.fn(),
    approval: vi.fn(),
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
async function renderEditor(mode: OperationType, active = true) {
  const store = useWorkbenchStore.getState();
  if (mode === OperationType.ADDNEW) store.openAddNewTab('office', editKey, undefined, page);
  else store.openBillTab('office', editKey, detail.id, mode, undefined, page);
  const tab = currentTab();
  await render(
    <BillEditPage
      active={active}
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
  expect(button('下推')).toBeUndefined();
  expect(button('上下游')).toBeUndefined();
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

it('未保存的编辑不能用于下推，仍可联查原单', async () => {
  await renderEditor(OperationType.EDIT);
  expect(button('下推')?.disabled).toBe(false);
  await fill('values_subject', '出差内容已改');
  expect(button('下推')?.disabled).toBe(true);
  expect(button('上下游')?.disabled).toBe(false);
});

it('提交后保留的查看页签在审批退回后恢复编辑、表单联动和重新提交', async () => {
  cacheDefinition({ ...published, definition: { ...definition, workflowEnabled: true } });
  const key = billQueryKeys.detail(revision, detail.id);
  const submitted = { ...detail, currentInstanceId: 'round-1', billStatus: 'B' };
  client.setQueryData(key, submitted);
  await renderEditor(OperationType.VIEW);
  expect(input('values_subject').disabled).toBe(true);

  await act(async () => {
    client.setQueryData(key, {
      ...submitted,
      version: 4,
      billStatus: 'A',
      values: { ...detail.values, reason: null },
    });
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(input('values_subject').disabled).toBe(false);
  await fill('values_subject', '再次出差');
  expect(input('values_reason').value).toBe('再次出差');
  await click('提交');
  expect(billApi.submit).toHaveBeenCalledWith(
    expect.objectContaining({ version: 4, requestId: expect.any(String) }),
  );
});

it('审批退回后失去保存权限仍保持只读', async () => {
  cacheDefinition({
    ...published,
    permissions: ['listPage', 'detail'],
    definition: { ...definition, workflowEnabled: true },
  });
  client.setQueryData(billQueryKeys.detail(revision, detail.id), {
    ...detail,
    currentInstanceId: 'round-1',
  });
  await renderEditor(OperationType.VIEW);
  expect(input('values_subject').disabled).toBe(true);
  expect(button('提交')).toBeUndefined();
});

it('启用审批后同内容重试沿用请求号，修改后发起新提交', async () => {
  cacheDefinition({ ...published, definition: { ...definition, workflowEnabled: true } });
  const submit = vi.mocked(billApi.submit);
  submit.mockRejectedValueOnce(new Error('网络中断')).mockRejectedValueOnce(new Error('网络中断'));
  await renderEditor(OperationType.EDIT);
  await fill('values_reason', '方案评审');
  await click('提交');
  await click('提交');
  await fill('values_reason', '方案评审与复盘');
  await click('提交');
  const requests = submit.mock.calls.map(([command]) => command.requestId);
  expect(requests).toHaveLength(3);
  expect(requests[0]).toMatch(/^[a-f0-9-]{36}$/i);
  expect(requests[1]).toBe(requests[0]);
  expect(requests[2]).not.toBe(requests[0]);
});

it.each([true, false])('按入口核验并只读回放本轮冻结的单据，原单入口 %s', async (fromBill) => {
  const snapshot = {
    definition: { ...definition, name: '历史出差申请' },
    publishedVersion: 2,
    record: { ...detail, billStatus: 'B', values: { ...detail.values, subject: '本轮出差' } },
  };
  vi.mocked(billApi.approval).mockResolvedValue(snapshot);
  const context = {
    businessType: page.objectKey,
    businessId: detail.id,
    businessAuthorized: String(fromBill),
  };
  await render(
    <BillApprovalView
      active
      context={context}
      resourceId="instance"
      sidePanel={<span>审批材料侧栏</span>}
    />,
  );
  await vi.waitFor(async () => {
    await act(async () => new Promise<void>((resolve) => setTimeout(resolve, 10)));
    expect(container.textContent).toContain('审批材料侧栏');
  });
  expect(billApi.approval).toHaveBeenCalledWith(page.objectKey, detail.id, 'instance', fromBill);
  expect(container.textContent).toContain('历史出差申请');
  expect(input('values_subject').value).toBe('本轮出差');
  expect(button('保存')).toBeUndefined();
  expect(button('提交')).toBeUndefined();
  expect(billApi.detail).not.toHaveBeenCalled();
  expect(billApi.referenceOptions).not.toHaveBeenCalled();
});

it('目标单保存后使同对象的其他单据、跨对象来源和关系过期，保留定义及其他领域查询', async () => {
  const related = [
    billQueryKeys.detail(revision, 'other'),
    billQueryKeys.list({ objectKey: 'demo.office.source', publishedVersion: 2 }),
    billPushKeys.relations({
      objectKey: page.objectKey,
      id: 'other',
      expectedOrgId: published.orgId,
    }),
  ];
  const other = ['demo', 'unrelated'];
  for (const key of [...related, other]) client.setQueryData(key, []);
  await renderEditor(OperationType.EDIT);
  await click('保存');
  expect(billApi.save).toHaveBeenCalledOnce();
  expect(related.every((key) => client.getQueryState(key)?.isInvalidated)).toBe(true);
  expect(client.getQueryState(billQueryKeys.definition(page.objectKey))?.isInvalidated).toBe(false);
  expect(client.getQueryState(other)?.isInvalidated).toBe(false);
});

it('反写后后台页签重新激活时才读取源单，保留本地编辑和原并发版本', async () => {
  await renderEditor(OperationType.EDIT);
  await fill('values_subject', '本地修改');
  await renderEditor(OperationType.EDIT, false);
  vi.mocked(billApi.detail).mockResolvedValue({
    ...detail,
    version: 4,
    values: { ...detail.values, subject: '新值' },
  });
  await act(async () => invalidateRelatedBills(client));
  expect(billApi.detail).not.toHaveBeenCalled();
  await renderEditor(OperationType.EDIT);
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(billApi.detail).toHaveBeenCalledOnce();
  expect(input('values_subject').value).toBe('本地修改');
  expect(button('下推')?.disabled).toBe(true);
  await click('保存');
  expect(billApi.save).toHaveBeenCalledWith(expect.objectContaining({ version: 3 }));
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

function referenceDefinition() {
  const model = structuredClone(definition);
  model.plugins = [];
  const fields = model.entities[0]!.fields;
  fields[2] = {
    ...fields[2]!,
    name: '项目',
    type: 'REFERENCE',
    target: 'BILL',
    objectRef: {
      objectKey: 'demo.office.project',
      version: 2,
      nameFieldId: 'title',
      properties: [
        { id: 'field:place', name: '目的地', type: 'TEXT' },
        { id: 'bizDate', name: '业务日期', type: 'DATE' },
        { id: 'billStatus', name: '单据状态', type: 'TEXT' },
      ],
    },
    rules: {
      filter: { attribute: 'field:place', operator: 'PREFIX', fieldId: 'subject' },
      display: 'both',
    },
  };
  fields[1]!.rules = {
    defaultSource: 'REFERENCE',
    defaultFieldId: 'applicant',
    referenceProperty: 'field:place',
  };
  return model;
}

const project = {
  id: '9223372036854775806',
  number: 'XM01',
  name: '试点项目',
  properties: { 'field:place': '深圳', bizDate: '2026-05-06', billStatus: 'B' },
};
const projects = { records: [project], total: 1, pageNum: 1, pageSize: 20 };

it('隐藏引用时同步还原随引用带出的值，保留独立手填内容，隐藏的接收字段新行留空', () => {
  const model = referenceDefinition();
  const fields = model.entities[0]!.fields;
  const visibleWhen = { fieldId: 'subject', operator: 'EQ' as const, value: '显示' };
  fields[2]!.rules = { visibleWhen };
  function settle(reason: string, previous?: BillRecord) {
    const values: Record<string, unknown> = { subject: '隐藏', reason, applicant: project };
    const apply = createBillFormRules(model, previous);
    apply(
      {
        getFieldValue: () => values,
        setFieldValue: (path, value) => {
          values[String((path as string[]).at(-1))] = value;
        },
      },
      { values: { subject: '隐藏' } },
    );
    return values;
  }
  expect(settle('深圳')).toMatchObject({ reason: null, applicant: null });
  expect(settle('深圳', detail)).toMatchObject({ reason: '开会', applicant: { id: 'visitor' } });
  expect(settle('手工录入')).toMatchObject({ reason: '手工录入', applicant: null });
  fields[2]!.rules = {};
  fields[1]!.rules = { ...fields[1]!.rules, visibleWhen };
  expect(settle('深圳')).toMatchObject({ reason: null, applicant: project });
  expect(settle('深圳', detail)).toMatchObject({ reason: '开会', applicant: project });
});

it('对象参照按同行条件分页，展示选中属性并按原值带出，手改保留，清空引用同步清空带出字段', async () => {
  const model = referenceDefinition();
  model.entities[0]!.fields[2]!.objectRef!.properties.push({
    id: 'field:title',
    name: '项目名称',
    type: 'TEXT',
  });
  cacheDefinition({ ...published, definition: model });
  vi.mocked(billApi.referenceOptions).mockImplementation(async (_revision, _field, params) =>
    params.filterValue === '深'
      ? {
          ...projects,
          records: [
            { ...project, properties: { ...project.properties, 'field:title': project.name } },
          ],
        }
      : { ...projects, records: [], total: 0 },
  );
  await renderEditor(OperationType.ADDNEW);
  const selector = container.querySelector<HTMLButtonElement>('button[aria-label="选择项目"]')!;
  expect(selector.disabled).toBe(true);
  await fill('values_subject', '深');
  await act(async () => selector.click());
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(billApi.referenceOptions).toHaveBeenCalledWith(
    revision,
    'applicant',
    expect.objectContaining({ filterValue: '深', pageSize: 20 }),
  );
  const dialog = document.querySelector('[role="dialog"]')!;
  expect(dialog.textContent).toContain('单据编号');
  expect(dialog.textContent).toContain('项目名称');
  expect(dialog.textContent).toContain('目的地');
  const row = dialog.querySelector('tr[data-row-key="' + project.id + '"]')!;
  expect(row.textContent?.match(/试点项目/g)).toHaveLength(1);
  expect(row.textContent).toContain('深圳');
  expect(row.textContent).toContain('2026-05-06');
  expect(row.textContent).toContain('已提交');
  await act(async () => {
    row.dispatchEvent(new MouseEvent('dblclick', { bubbles: true }));
  });
  expect(input('values_applicant').value).toBe('XM01 · 试点项目');
  expect(input('values_reason').value).toBe('深圳');
  await fill('values_reason', '手填地点');
  await fill('values_subject', '京');
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(input('values_reason').value).toBe('手填地点');
  expect(input('values_applicant').value).toBe('引用已失效');
  await act(async () =>
    container.querySelector<HTMLButtonElement>('button[aria-label="清空选择"]')!.click(),
  );
  expect(input('values_reason').value).toBe('');
});

it('确认原引用或失效占位不覆盖手填值，改选其他记录才重新带出', async () => {
  const model = referenceDefinition();
  cacheDefinition({ ...published, definition: model });
  const next = { ...project, id: '99', name: '新项目', properties: { 'field:place': '北京' } };
  vi.mocked(billApi.referenceOptions).mockImplementation(async (_revision, _field, params) => {
    const match = params.filterValue === '深' ? project : next;
    const records = !params.ids || params.ids.includes(match.id) ? [match] : [];
    return { ...projects, records, total: records.length };
  });
  await renderEditor(OperationType.ADDNEW);
  async function choose(id?: string) {
    await act(async () =>
      container.querySelector<HTMLButtonElement>('button[aria-label="选择项目"]')!.click(),
    );
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
    const dialog = document.querySelector('[role="dialog"]')!;
    await act(async () => {
      if (id) {
        const row = dialog.querySelector('tr[data-row-key="' + id + '"]')!;
        row.dispatchEvent(new MouseEvent('dblclick', { bubbles: true }));
      } else {
        [...dialog.querySelectorAll('button')]
          .find((item) => item.textContent?.replace(/\s/g, '') === '确定')!
          .click();
      }
    });
  }
  await fill('values_subject', '深');
  await choose(project.id);
  await fill('values_reason', '手填地点');
  await fill('values_subject', '北');
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(input('values_applicant').value).toBe('引用已失效');
  await choose();
  expect(input('values_reason').value).toBe('手填地点');
  await choose(next.id);
  expect(input('values_reason').value).toBe('北京');
  await fill('values_reason', '调整地点');
  await choose(next.id);
  expect(input('values_reason').value).toBe('调整地点');
});

it.each(['applicant', 'flight'])(
  '引用 %s 先返回时，待显隐条件确定后再带出属性及同行默认值',
  async (first) => {
    const model = referenceDefinition();
    const fields = model.entities[0]!.fields;
    fields[2]!.rules = { defaultValue: project.id };
    fields[3] = { ...fields[2]!, id: 'flight', key: 'flight', name: '关联项目' };
    fields[0]!.rules = {
      defaultSource: 'REFERENCE',
      defaultFieldId: 'flight',
      referenceProperty: 'name',
    };
    fields[1]!.rules!.visibleWhen = { fieldId: 'subject', operator: 'NOT_EMPTY' };
    fields.push({
      id: 'summary',
      key: 'summary',
      name: '摘要',
      type: 'TEXT',
      rules: { defaultSource: 'FIELD', defaultFieldId: 'reason' },
    });
    model.layout.children![0]!.children!.push({
      type: 'Field',
      id: 'summaryCtl',
      fieldId: 'summary',
    });
    cacheDefinition({ ...published, definition: model });
    const complete = new Map<string, () => void>();
    vi.mocked(billApi.referenceOptions).mockImplementation(
      (_revision, field) =>
        new Promise<typeof projects>((resolve) => {
          complete.set(field, () => resolve(projects));
        }),
    );
    await renderEditor(OperationType.ADDNEW);
    async function resolve(field: string) {
      await act(async () => {
        complete.get(field)!();
      });
      // 等待当前引用确实回显后再释放下一个请求，保证测到预定的返回顺序。
      await vi.waitFor(() => expect(input('values_' + field).value).toBe(project.name));
    }
    await resolve(first);
    expect(input('values_summary').value).toBe('');
    await resolve(first === 'applicant' ? 'flight' : 'applicant');
    expect(input('values_subject').value).toBe(project.name);
    await vi.waitFor(() => expect(input('values_summary').value).toBe('深圳'));
    expect(input('values_reason').value).toBe('深圳');
  },
);

it('新增时按 ID 解析固定引用的属性，编辑保存仅含标识和可编辑的带出值', async () => {
  const model = referenceDefinition();
  model.entities[0]!.fields[2]!.rules = { defaultValue: project.id };
  model.entities[0]!.fields[0]!.rules = { defaultSource: 'FIELD', defaultFieldId: 'reason' };
  cacheDefinition({ ...published, definition: model });
  vi.mocked(billApi.referenceOptions).mockResolvedValue(projects);
  await renderEditor(OperationType.ADDNEW);
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(input('values_applicant').value).toBe('试点项目');
  expect(input('values_reason').value).toBe('深圳');
  expect(input('values_subject').value).toBe('深圳');
  await fill('values_subject', '测试引用');
  await fill('values_reason', '手动更改');
  await click('保存');
  expect(billApi.save).toHaveBeenCalledWith(
    expect.objectContaining({
      values: {
        applicant: project.id,
        subject: '测试引用',
        reason: '手动更改',
        flight: null,
      },
    }),
  );
});

it('解析固定引用前保存时，同行默认值链交给服务端补齐，主动清空仍传空值', async () => {
  const model = referenceDefinition();
  const fields = model.entities[0]!.fields;
  fields[2]!.rules = { defaultValue: project.id };
  fields[0]!.required = false;
  fields[0]!.rules = { defaultSource: 'FIELD', defaultFieldId: 'reason' };
  fields[3] = {
    ...fields[3]!,
    type: 'TEXT',
    rules: { defaultSource: 'FIELD', defaultFieldId: 'subject' },
  };
  cacheDefinition({ ...published, definition: model });
  let complete!: (page: typeof projects) => void;
  vi.mocked(billApi.referenceOptions).mockImplementationOnce(
    () =>
      new Promise<typeof projects>((resolve) => {
        complete = resolve;
      }),
  );
  await renderEditor(OperationType.ADDNEW);
  await fill('values_flight', '手工录入');
  await fill('values_flight', '');
  await click('保存');
  expect(billApi.save).toHaveBeenCalledWith(
    expect.objectContaining({ values: { applicant: project.id, flight: null } }),
  );
  await act(async () => complete(projects));
});

it('只读历史单缺少目标对象访问权时隐藏标识，已有的手填内容保留', async () => {
  cacheDefinition({ ...published, definition: referenceDefinition() });
  client.setQueryData(billQueryKeys.detail(revision, detail.id), {
    ...detail,
    values: { ...detail.values, applicant: project.id },
    labels: {},
  });
  await renderEditor(OperationType.VIEW);
  expect(input('values_applicant').value).toBe('引用已失效');
  expect(input('values_reason').value).toBe('开会');
  expect(billApi.referenceOptions).not.toHaveBeenCalled();
});

it('同一对象在不同字段中复制只传标识，名称和带出项按目标字段重新解析', async () => {
  const model = referenceDefinition();
  const fields = model.entities[0]!.fields;
  fields[2]!.rules = {};
  fields[3] = {
    ...fields[3]!,
    name: '结算项目',
    type: 'REFERENCE',
    target: 'BILL',
    objectRef: {
      objectKey: 'demo.office.project',
      version: 2,
      nameFieldId: 'shortTitle',
      properties: [{ id: 'field:code', name: '结算编码', type: 'TEXT' }],
    },
  };
  fields[1]!.rules = {
    defaultSource: 'REFERENCE',
    defaultFieldId: 'flight',
    referenceProperty: 'field:code',
  };
  model.plugins = [
    {
      id: 'copy',
      key: 'copyValue',
      enabled: true,
      event: 'form.change',
      bindings: { source: 'applicant', target: 'flight' },
    },
  ];
  cacheDefinition({ ...published, definition: model });
  vi.mocked(billApi.referenceOptions).mockImplementation(async (_revision, fieldId) =>
    fieldId === 'flight'
      ? {
          ...projects,
          records: [
            {
              id: project.id,
              number: project.number,
              name: '结算专用名称',
              properties: { 'field:code': 'JS002' },
            },
          ],
        }
      : projects,
  );
  await renderEditor(OperationType.ADDNEW);
  await act(async () =>
    container.querySelector<HTMLButtonElement>('button[aria-label="选择项目"]')!.click(),
  );
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  const row = document.querySelector('tr[data-row-key="' + project.id + '"]')!;
  await act(async () => {
    row.dispatchEvent(new MouseEvent('dblclick', { bubbles: true }));
  });
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(billApi.referenceOptions).toHaveBeenCalledWith(
    revision,
    'flight',
    expect.objectContaining({ ids: [project.id] }),
  );
  expect(input('values_flight').value).toBe('结算专用名称');
  expect(input('values_reason').value).toBe('JS002');
});

it('默认引用请求返回时保留用户刚清空的字段', async () => {
  const model = referenceDefinition();
  model.entities[0]!.fields[2]!.rules = { defaultValue: project.id };
  cacheDefinition({ ...published, definition: model });
  let complete!: (page: typeof projects) => void;
  vi.mocked(billApi.referenceOptions).mockImplementationOnce(
    () =>
      new Promise<typeof projects>((resolve) => {
        complete = resolve;
      }),
  );
  await renderEditor(OperationType.ADDNEW);
  await fill('values_subject', '稍后解析');
  await fill('values_reason', '临时填写');
  await fill('values_reason', '');
  await act(async () => {
    complete(projects);
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  await vi.waitFor(() => expect(input('values_applicant').value).toBe('试点项目'));
  expect(input('values_reason').value).toBe('');
  await click('保存');
  expect(billApi.save).toHaveBeenCalledWith(
    expect.objectContaining({ values: expect.objectContaining({ reason: null }) }),
  );
});

it('同一编辑页合并同字段和条件的回显请求，不串用其他条件的候选', async () => {
  const resolve = createReferenceResolver(revision);
  vi.mocked(billApi.referenceOptions).mockImplementation(
    async (_revision, _field, { filterValue, ids }) => {
      const records = ids!.map((id) => ({ id, name: String(filterValue) + id })).reverse();
      return { ...projects, records, total: records.length };
    },
  );
  const [first, second, other] = await Promise.all([
    resolve('applicant', '南', ['1', '2']),
    resolve('applicant', '南', ['2', '3']),
    resolve('applicant', '北', ['2']),
  ]);
  expect(first.map((item) => item.name)).toEqual(['南1', '南2']);
  expect(second.map((item) => item.name)).toEqual(['南2', '南3']);
  expect(other[0]!.name).toBe('北2');
  expect(billApi.referenceOptions).toHaveBeenCalledTimes(2);
  expect(billApi.referenceOptions).toHaveBeenCalledWith(
    revision,
    'applicant',
    expect.objectContaining({ filterValue: '南', ids: ['1', '2', '3'] }),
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
  expect(vi.mocked(billApi.submit).mock.calls[0]![0]).not.toHaveProperty('requestId');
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
