// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { act, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import { OperationType } from '@/domain/common/page/types';
import { getRegisteredPage } from '@/domain/common/registry/componentRegistry';
import { useUserStore } from '@/stores/user';
import { useWorkbenchStore } from '@/stores/workbench';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { billPushKeys, invalidateRelatedBills } from '../billConversion/runtime/queryKeys';
import { appInfo, resetWorkbench } from '@/test/workbenchFixture';
import { billApi } from './api';
import { attachmentArea, designIndex, newDefinition } from '../billDesign/model';
import Canvas from '../billDesign/Canvas';
import { createBillFormRules } from './billFormRules';
import { billQueryKeys, masterDataRefreshKeys } from './queryKeys';
import { listSources, listViewOf } from './listModel';
import { listReferenceQuery } from './useListReferenceLabels';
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
    execute: vi.fn(),
    previewAction: vi.fn(),
    executeBatch: vi.fn(),
    submit: vi.fn(),
    approval: vi.fn(),
    referenceOptions: vi.fn(),
    tree: vi.fn(),
    setEnabled: vi.fn(),
  },
}));
const feedback = vi.hoisted(() => ({
  success: vi.fn(),
  warning: vi.fn(),
  info: vi.fn(),
  fromError: vi.fn(),
}));
const confirm = vi.hoisted(() => vi.fn());
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => feedback,
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => confirm,
}));

const page = { objectKey: 'demo.office.travel_request', name: '出差申请' };
const attachments = {
  title: '出差材料',
  collapsed: false,
  requiredOnSubmit: true,
  maxCount: 1,
  showUploader: false,
  showTime: false,
  allowRemark: false,
};
const material = {
  id: '101',
  businessAttachmentId: '201',
  originalName: '行程说明.pdf',
  mimeType: 'application/pdf',
  uploaderName: '原申请人',
  createTime: '2026-12-09 07:00:00',
  remark: '第一轮出差',
};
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
  vi.mocked(billApi.tree).mockResolvedValue({
    objectKind: 'BILL',
    structure: 'FLAT',
    nodes: [],
    columns: [],
  });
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
    requestId: expect.any(String),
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

it('隐藏字段不渲染，角色只读字段拒绝插件回填，保存不会带出受限单头和明细', async () => {
  const limits: Record<string, 'HIDDEN' | 'READ_ONLY'> = {
    cost: 'HIDDEN',
    applicant: 'HIDDEN',
    reason: 'READ_ONLY',
  };
  cacheDefinition({
    ...published,
    definition: {
      ...definition,
      entities: definition.entities.map((entity) => ({
        ...entity,
        fields: entity.fields.map((field) => ({
          ...field,
          access: limits[field.id],
        })),
      })),
    },
  });
  await renderEditor(OperationType.EDIT);
  expect(container.textContent).not.toContain('费用');
  expect(container.textContent).not.toContain('申请人');
  expect(input('values_reason').disabled).toBe(true);
  await fill('values_subject', '新主题');
  await click('保存');
  const [command] = vi.mocked(billApi.save).mock.calls[0]!;
  expect(command.values).toEqual({ subject: '新主题', flight: false });
  expect(command.entries.items?.[0]?.values).not.toHaveProperty('cost');
});

it('单据归属默认取当前用户，提交缺件时保留表单并允许暂存', async () => {
  cacheDefinition({
    ...published,
    definition: {
      ...definition,
      attachments,
      dataPolicy: { selfField: 'applicant', actions: ['read'] },
    },
  });
  await renderEditor(OperationType.ADDNEW);
  await fill('values_subject', '申请出差');
  expect(button('上传附件')?.disabled).toBe(false);
  expect(container.textContent).toContain('提交时必传，最多1件');
  await click('提交');
  expect(feedback.warning).toHaveBeenCalledWith('请上传出差材料');
  expect(billApi.submit).not.toHaveBeenCalled();
  await click('保存');
  expect(billApi.save).toHaveBeenCalledWith(
    expect.objectContaining({
      values: expect.objectContaining({ applicant: 'test' }),
      attachmentIds: [],
      attachmentUploadSessions: {},
    }),
  );
});

it('来源字段只读，历史材料只允许从本单移除，暂存清空选择', async () => {
  cacheDefinition({ ...published, definition: { ...definition, attachments } });
  client.setQueryData(billQueryKeys.detail(revision, detail.id), {
    ...detail,
    lockedFields: ['subject'],
    attachments: [material],
    retainedAttachmentIds: [material.id],
  });
  await renderEditor(OperationType.EDIT);
  expect(input('values_subject').disabled).toBe(true);
  expect(button('上传附件')?.disabled).toBe(true);
  expect(container.textContent).toContain(material.originalName);
  expect(container.textContent).not.toContain(material.uploaderName);
  expect(container.textContent).not.toContain(material.createTime);
  expect(container.textContent).not.toContain(material.remark);
  await click('从本单移除');
  expect(button('上传附件')?.disabled).toBe(false);
  expect(button('下推')?.disabled).toBe(true);
  await click('保存');
  expect(billApi.save).toHaveBeenCalledWith(
    expect.objectContaining({
      version: detail.version,
      attachmentIds: [],
      values: detail.values,
    }),
  );
});

it.each([
  { kind: '下推', lockedFields: ['reason'], expected: '开会' },
  { kind: '手建', lockedFields: [], expected: '补录说明' },
])(
  '$kind草稿跳过本人和冻结字段的插件回填，其他联动与保存照常执行',
  async ({ lockedFields, expected }) => {
    cacheDefinition({
      ...published,
      definition: {
        ...definition,
        dataPolicy: { selfField: 'applicant', actions: ['read', 'save'] },
        plugins: [
          {
            id: 'clearApplicant',
            key: 'clearValue',
            enabled: true,
            event: 'form.change',
            triggerId: 'subject',
            bindings: { target: 'applicant' },
          },
          {
            id: 'copyReason',
            key: 'copyValue',
            enabled: true,
            event: 'form.change',
            bindings: { source: 'subject', target: 'reason' },
          },
        ],
      },
    });
    client.setQueryData(billQueryKeys.detail(revision, detail.id), { ...detail, lockedFields });
    await renderEditor(OperationType.EDIT);
    await fill('values_subject', '补录说明');
    expect(input('values_reason').value).toBe(expected);
    await click('保存');
    expect(billApi.save).toHaveBeenCalledWith(
      expect.objectContaining({
        values: { ...detail.values, subject: '补录说明', reason: expected },
      }),
    );
  },
);

function editButtonLabels() {
  return Array.from(container.querySelectorAll('.sm-edit-header-actions button'), (item) =>
    item.textContent?.replace(/\s/g, ''),
  );
}

it('日期时间控件预览和新建均使用北京时间并在保存中保留秒数', async () => {
  const configured: BillDefinition = {
    ...definition,
    plugins: [],
    entities: definition.entities.map((entity) => ({
      ...entity,
      fields: entity.fields.map((field) =>
        field.id === 'reason'
          ? {
              ...field,
              type: 'DATETIME',
              name: '报修时间',
              rules: { defaultValue: '2030-05-01 23:59:59' },
            }
          : field,
      ),
    })),
  };
  await render(<BillPreview definition={configured} onExit={vi.fn()} />);
  expect(input('values_reason').value).toBe('2030-05-01 23:59:59');
  cacheDefinition({ ...published, definition: configured });
  await renderEditor(OperationType.ADDNEW);
  expect(input('values_reason').value).toBe('2030-05-01 23:59:59');
  await fill('values_subject', '报修');
  await click('保存');
  expect(vi.mocked(billApi.save).mock.calls[0]?.[0].values.reason).toBe('2030-05-01 23:59:59');
});

it('预览与真实表单保持配置顺序，预览只执行本地校验，真实命令按授权展示', async () => {
  const configured: BillDefinition = {
    ...definition,
    commands: [
      { id: 'send', operation: 'submit', name: '发起审批', positions: ['edit'] },
      { id: 'inspect', operation: 'validate', name: '检查申请', positions: ['edit'] },
      { id: 'trim', operation: 'custom', name: '整理文本', icon: 'edit', positions: ['edit'] },
      { id: 'draft', operation: 'save', name: '保存申请', positions: ['edit'] },
      { id: 'remove', operation: 'delete', name: '只在列表显示', positions: ['list'] },
    ],
  };
  const exit = vi.fn();
  await render(<BillPreview definition={configured} onExit={exit} />);
  expect(editButtonLabels()).toEqual(['发起审批', '检查申请', '整理文本', '保存申请', '退出']);
  expect(button('整理文本')?.querySelector('svg')).not.toBeNull();
  expect(button('校验表单')).toBeUndefined();
  await fill('values_subject', '出差计划');
  await click('发起审批');
  await click('整理文本');
  await click('保存申请');
  await click('检查申请');
  expect(feedback.info).toHaveBeenCalledTimes(3);
  expect(feedback.success).toHaveBeenCalledWith('表单校验通过');
  await click('退出');
  expect(exit).toHaveBeenCalledOnce();
  for (const method of Object.values(billApi)) expect(method).not.toHaveBeenCalled();

  cacheDefinition({
    ...published,
    definition: configured,
    permissions: ['listPage', 'detail', 'save'],
  });
  await renderEditor(OperationType.ADDNEW);
  expect(editButtonLabels()).toEqual(['检查申请', '保存申请', '退出']);
  await fill('values_subject', '正式申请');
  await click('保存申请');
  expect(billApi.save).toHaveBeenCalledOnce();
});

it('按钮复用原生校验和保存，自定义操作只提交已保存记录的身份与版本', async () => {
  const configured: BillDefinition = {
    ...definition,
    commands: [
      { id: 'save_as', operation: 'save', name: '保存申请', positions: ['edit'] },
      { id: 'inspect', operation: 'validate', name: '检查申请', positions: ['edit'] },
      {
        id: 'trim',
        operation: 'custom',
        name: '整理文本',
        positions: ['edit'],
        enabledWhen: { fieldId: 'subject', operator: 'NOT_EMPTY' },
      },
      {
        id: 'locked',
        operation: 'custom',
        name: '仅北京可用',
        positions: ['edit'],
        enabledWhen: { fieldId: 'subject', operator: 'EQ', value: '北京' },
      },
      { id: 'denied', operation: 'custom', name: '未授权操作', positions: ['edit'] },
    ],
  };
  cacheDefinition({
    ...published,
    definition: configured,
    permissions: [...published.permissions, 'command_trim', 'command_locked'],
  });
  vi.mocked(billApi.execute).mockResolvedValue(detail.id);
  await renderEditor(OperationType.EDIT);
  expect(editButtonLabels().slice(0, 5)).toEqual([
    '保存申请',
    '提交',
    '检查申请',
    '整理文本',
    '仅北京可用',
  ]);
  expect(editButtonLabels().at(-1)).toBe('退出');
  expect(button('保存')).toBeUndefined();
  expect(button('未授权操作')).toBeUndefined();
  expect(button('仅北京可用')?.disabled).toBe(true);
  await click('整理文本');
  await act(async () => {
    await confirm.mock.calls.at(-1)![0].onConfirm();
  });
  expect(billApi.execute).toHaveBeenCalledExactlyOnceWith(
    { ...revision, expectedOrgId: 'org' },
    detail,
    'trim',
  );
  await fill('values_subject', '改动后');
  await click('检查申请');
  expect(feedback.success).toHaveBeenCalledWith('表单校验通过');
  expect(billApi.save).not.toHaveBeenCalled();
  expect(button('整理文本')?.disabled).toBe(true);
  await click('保存申请');
  expect(billApi.save).toHaveBeenCalledOnce();
});

it('分录命令先预览父行与变化，确认后仍只提交已保存的记录版本', async () => {
  const action = {
    id: 'fill',
    operation: 'custom' as const,
    name: '补齐计划',
    positions: ['edit' as const],
    preview: true,
  };
  cacheDefinition({
    ...published,
    definition: { ...definition, commands: [action] },
    permissions: [...published.permissions, 'command_fill'],
  });
  vi.mocked(billApi.previewAction).mockResolvedValue([
    {
      id: detail.id,
      success: true,
      message: '保存预检通过',
      changes: [
        {
          entity: '交货计划',
          parentPosition: 2,
          position: 3,
          field: '数量',
          value: '7.5',
          inserted: true,
        },
      ],
    },
  ]);
  vi.mocked(billApi.execute).mockResolvedValue(detail.id);
  await renderEditor(OperationType.EDIT);
  await click('补齐计划');
  expect(billApi.previewAction).toHaveBeenCalledExactlyOnceWith(
    { ...revision, expectedOrgId: 'org' },
    [detail],
    action,
  );
  expect(document.body.textContent).toContain('父行 2 / 交货计划第 3 行');
  expect(billApi.execute).not.toHaveBeenCalled();
  const confirmButton = [...document.body.querySelectorAll('button')].find(
    (element) => element.textContent?.replace(/\s/g, '') === '确认执行',
  );
  await act(async () => confirmButton!.click());
  expect(billApi.execute).toHaveBeenCalledExactlyOnceWith(
    { ...revision, expectedOrgId: 'org' },
    detail,
    'fill',
  );
});

it('点击前置处理器可以取消写入，补齐字段后才继续', async () => {
  cacheDefinition({
    ...published,
    definition: {
      ...definition,
      plugins: [
        {
          id: 'need',
          key: 'requireFormValue',
          event: 'form.buttonClick',
          enabled: true,
          bindings: { source: 'subject' },
        },
      ],
    },
  });
  await renderEditor(OperationType.ADDNEW);
  await click('保存');
  expect(billApi.save).not.toHaveBeenCalled();
  expect(feedback.warning).toHaveBeenCalledWith(expect.stringContaining('插件已阻止'));
  await fill('values_subject', '完整');
  await click('保存');
  expect(billApi.save).toHaveBeenCalledOnce();
});

it('未保存的编辑不能用于下推，仍可联查原单', async () => {
  await renderEditor(OperationType.EDIT);
  expect(button('下推')?.disabled).toBe(false);
  await fill('values_subject', '出差内容已改');
  expect(button('下推')?.disabled).toBe(true);
  expect(button('上下游')?.disabled).toBe(false);
});

it('跨组织只读单保留联查，本组织只读单仍可按规则下推', async () => {
  const key = billQueryKeys.detail(revision, detail.id);
  client.setQueryData(key, { ...detail, rowActions: [] });
  await renderEditor(OperationType.VIEW);
  expect(button('下推')?.disabled).toBe(true);
  expect(button('上下游')?.disabled).toBe(false);
  await act(async () => {
    client.setQueryData(key, { ...detail, rowActions: ['push'] });
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(button('下推')?.disabled).toBe(false);
  expect(button('保存')).toBeUndefined();
});

it('编辑中收窄行权限时保留输入，保存、提交和附件上传跟随最新详情', async () => {
  cacheDefinition({ ...published, definition: { ...definition, attachments } });
  const key = billQueryKeys.detail(revision, detail.id);
  client.setQueryData(key, { ...detail, rowActions: ['save'] });
  await renderEditor(OperationType.EDIT);
  expect(button('保存')).toBeDefined();
  expect(button('提交')).toBeUndefined();
  expect(button('上传附件')?.disabled).toBe(false);
  await fill('values_subject', '保留修改');
  await act(async () => {
    client.setQueryData(key, { ...detail, rowActions: [] });
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(input('values_subject').value).toBe('保留修改');
  expect(input('values_subject').disabled).toBe(true);
  expect(button('保存')).toBeUndefined();
  expect(button('提交')).toBeUndefined();
  expect(button('上传附件')).toBeUndefined();
  expect(billApi.save).not.toHaveBeenCalled();
  expect(billApi.submit).not.toHaveBeenCalled();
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

it('新单保存超时后改点审批提交，仍使用同一创建请求', async () => {
  cacheDefinition({ ...published, definition: { ...definition, workflowEnabled: true } });
  vi.mocked(billApi.save).mockRejectedValueOnce(new Error('网络中断'));
  vi.mocked(billApi.submit).mockRejectedValueOnce(new Error('网络中断'));
  await renderEditor(OperationType.ADDNEW);
  await fill('values_subject', '申请出差');
  await click('保存');
  await click('提交');
  const request = vi.mocked(billApi.save).mock.calls[0]![0].requestId;
  expect(request).toMatch(/^[a-f0-9-]{36}$/i);
  expect(vi.mocked(billApi.submit).mock.calls[0]![0].requestId).toBe(request);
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
    definition: {
      ...definition,
      name: '历史出差申请',
      attachments: { ...attachments, allowRemark: true },
    },
    publishedVersion: 2,
    record: {
      ...detail,
      billStatus: 'B',
      attachments: [material],
      values: { ...detail.values, subject: '本轮出差' },
    },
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
  expect(container.textContent).toContain(material.originalName);
  expect(container.textContent).toContain(material.remark);
  expect(button('上传附件')).toBeUndefined();
  expect(button('从本单移除')).toBeUndefined();
  expect(button('下载')?.disabled).toBe(false);
  expect(button('预览')?.disabled).toBe(false);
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

it.each(['预览', '编辑'])('%s表单提示当前版本的文本上下限，超长输入保留供修改', async (mode) => {
  const model = structuredClone(definition);
  model.plugins = [];
  model.entities[0]!.fields[0]!.maxLength = 800;
  model.entities[0]!.fields[1]!.maxLength = 120;
  model.entities[0]!.fields[1]!.rules = { minLength: 5 };
  if (mode === '预览') await render(<BillPreview definition={model} />);
  else {
    cacheDefinition({ ...published, definition: model });
    await renderEditor(OperationType.EDIT);
  }
  const overLimit = '验'.repeat(801);
  await fill('values_subject', overLimit);
  await fill('values_reason', '说明');
  await click(mode === '预览' ? '校验表单' : '保存');
  expect(container.textContent).toContain('最多填写 800 个字符');
  expect(container.textContent).toContain('需填写 5 至 120 个字符');
  expect(input('values_subject').value).toBe(overLimit);
  expect(billApi.save).not.toHaveBeenCalled();
  if (mode === '编辑') {
    const subject = '验'.repeat(800);
    const reason = '已补充说明';
    await fill('values_subject', subject);
    await fill('values_reason', reason);
    await click('保存');
    expect(billApi.save).toHaveBeenCalledWith(
      expect.objectContaining({ values: expect.objectContaining({ subject, reason }) }),
    );
  }
});

it.each([
  {
    minCount: 3,
    maxCount: 4,
    message: '需选择 3 至 4 项',
    toggle: 'bus',
    expected: ['rail', 'air', 'bus'],
  },
  { minCount: 0, maxCount: 1, message: '最多选择 1 项', toggle: 'air', expected: ['rail'] },
])(
  '多选超出范围时提示“$message”，修正后可保存',
  async ({ minCount, maxCount, message, toggle, expected }) => {
    const model = structuredClone(definition);
    model.entities[0]!.fields.push({
      id: 'transport',
      key: 'transport',
      name: '交通方式',
      type: 'MULTI_ENUM',
      options: [
        { value: 'rail', label: '高铁' },
        { value: 'air', label: '飞机' },
        { value: 'bus', label: '客车' },
        { value: 'ship', label: '轮船' },
      ],
      rules: { minCount, maxCount },
    });
    model.layout.children![0]!.children!.push({
      type: 'Field',
      id: 'transportCtl',
      fieldId: 'transport',
      input: { presentation: 'inline' },
    });
    cacheDefinition({ ...published, definition: model });
    await renderEditor(OperationType.ADDNEW);
    await fill('values_subject', '交通安排');
    const choose = (value: string) =>
      act(async () =>
        container
          .querySelector<HTMLInputElement>(`input[type="checkbox"][value="${value}"]`)!
          .click(),
      );
    await choose('rail');
    await choose('air');
    await click('保存');
    expect(container.textContent).toContain('交通方式' + message);
    expect(billApi.save).not.toHaveBeenCalled();
    await choose(toggle);
    await click('保存');
    expect(billApi.save).toHaveBeenCalledWith(
      expect.objectContaining({ values: expect.objectContaining({ transport: expected }) }),
    );
  },
);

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

const treeNode = { id: '5531', number: 'GZ', name: '广州分类', enabled: true };
const tree = {
  objectKind: 'MASTER_DATA' as const,
  structure: 'TREE' as const,
  nodes: [treeNode],
  columns: [],
};
const projectRecord = {
  id: detail.id,
  version: 3,
  number: project.number,
  values: { name: project.name },
  enabled: true,
  entries: {},
};
it('自动编码的资料新增时只读，保存时由服务端生成', async () => {
  setupMaster('FLAT', true);
  await renderEditor(OperationType.ADDNEW);
  expect(input('number').disabled).toBe(true);
  expect(input('number').placeholder).toBe('保存时自动生成');
  await fill('values_name', project.name);
  await click('保存');
  expect(billApi.save).toHaveBeenCalledOnce();
  expect(vi.mocked(billApi.save).mock.calls[0]![0].number).toBeUndefined();
});

function setupMaster(structure: 'TREE' | 'FLAT' | 'GROUPED', automaticNumber = false) {
  const model = newDefinition('demo.office', 'travel_request', '项目', 't_demo_project', {
    structure,
    scope: 'GLOBAL',
    group:
      structure === 'GROUPED'
        ? { objectKey: 'demo.office.category', version: 1, properties: [] }
        : undefined,
  });
  cacheDefinition({
    ...published,
    definition: { ...model, automaticNumber },
    permissions: ['listPage', 'detail', 'save', 'enable', 'disable'],
  });
  vi.mocked(billApi.tree).mockResolvedValue(tree);
  vi.mocked(billApi.listPage).mockResolvedValue({
    records: [projectRecord],
    total: 1,
    pageNum: 1,
    pageSize: 20,
  });
  client.setQueryData(billQueryKeys.detail(revision, detail.id), projectRecord);
}
async function settle() {
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
}
async function selectNode(scope: ParentNode) {
  const node = [...scope.querySelectorAll('span')].find(
    (item) => item.textContent?.includes('广州分类') && !item.children.length,
  );
  expect(node).toBeDefined();
  await act(async () => node!.click());
  await settle();
}

it('资料新增保存编码和名称，无业务日期、转换和审批入口', async () => {
  setupMaster('FLAT');
  await renderEditor(OperationType.ADDNEW);
  expect(billApi.tree).not.toHaveBeenCalled();
  expect(container.textContent).not.toContain('业务日期');
  expect(button('下推')).toBeUndefined();
  expect(button('提交')).toBeUndefined();
  await fill('number', ' XM01 ');
  await fill('values_name', project.name);
  await click('保存');
  expect(billApi.save).toHaveBeenCalledWith({
    ...revision,
    requestId: expect.any(String),
    expectedOrgId: 'org',
    number: project.number,
    values: { name: project.name },
    entries: {},
  });
});

it.each([true, false])('资料的编码保存后锁定，仅启用状态可修改名称，启用 %s', async (enabled) => {
  setupMaster('FLAT');
  client.setQueryData(billQueryKeys.detail(revision, detail.id), { ...projectRecord, enabled });
  await renderEditor(OperationType.EDIT);
  expect(input('number').disabled).toBe(true);
  expect(input('values_name').disabled).toBe(!enabled);
  if (!enabled) expect(button('保存')).toBeUndefined();
});

it('资料页签随列表启停更新只读状态和表头，保留未保存的输入', async () => {
  setupMaster('FLAT');
  const disabled = { ...projectRecord, enabled: false };
  vi.mocked(billApi.listPage).mockResolvedValue({
    records: [disabled],
    total: 1,
    pageNum: 1,
    pageSize: 20,
  });
  client.setQueryData(billQueryKeys.detail(revision, detail.id), disabled);
  await render(
    <BillListPage
      appNumber="office"
      componentKey={listKey}
      active
      title={page.name}
      tabKey="list"
    />,
  );
  await settle();
  await click(project.number);
  const opened = currentTab();
  expect(opened.billId).toBe(detail.id);
  expect(opened.operationType).toBe(OperationType.EDIT);
  await renderEditor(OperationType.EDIT);
  expect(input('values_name').disabled).toBe(true);
  expect(button('保存')).toBeUndefined();
  async function changeState(enabled: boolean, version: number) {
    await renderEditor(OperationType.EDIT, false);
    vi.mocked(billApi.detail).mockResolvedValue({ ...projectRecord, enabled, version });
    await act(async () => refreshEditQueries(client, masterDataRefreshKeys()));
    await renderEditor(OperationType.EDIT);
    await settle();
    expect(currentTab().key).toBe(opened.key);
  }
  await changeState(true, disabled.version + 1);
  expect(container.textContent).toContain('启用');
  expect(input('values_name').disabled).toBe(false);
  expect(button('保存')).toBeDefined();
  await fill('values_name', '暂未保存的项目');
  await changeState(false, disabled.version + 2);
  expect(container.textContent).toContain('停用');
  expect(input('values_name').value).toBe('暂未保存的项目');
  expect(input('values_name').disabled).toBe(true);
  expect(button('保存')).toBeUndefined();
  await changeState(true, disabled.version + 3);
  await click('保存');
  expect(billApi.save).toHaveBeenCalledWith(
    expect.objectContaining({
      version: disabled.version + 1,
      values: { name: '暂未保存的项目' },
    }),
  );
});

it('显式查看已启用的资料仍为只读', async () => {
  setupMaster('FLAT');
  await renderEditor(OperationType.VIEW);
  expect(input('values_name').disabled).toBe(true);
  expect(button('保存')).toBeUndefined();
});

it('有项目权限但没有分类权限时使用平铺列表，不显示空分类树', async () => {
  setupMaster('GROUPED');
  vi.mocked(billApi.tree).mockResolvedValue({ ...tree, structure: 'FLAT', nodes: [] });
  await render(
    <BillListPage
      appNumber="office"
      componentKey={listKey}
      active
      title={page.name}
      tabKey="list"
    />,
  );
  await settle();
  await settle();
  expect(billApi.listPage).toHaveBeenCalled();
  expect(container.textContent).toContain(project.number);
  expect(container.textContent).not.toContain('包含下级');
  expect(container.querySelector('[role="tree"]')).toBeNull();
});

it('树形资料维护支持范围查询、启停命令及版本保护，不显示物理删除和转换操作', async () => {
  setupMaster('TREE');
  const source = listSources(referenceDefinition()).get('applicant')!;
  const labels = listReferenceQuery(
    { ...revision, objectKey: 'demo.office.claim', orgId: 'org' },
    source,
    [projectRecord.id],
  );
  client.setQueryData(labels.queryKey, [project]);
  vi.mocked(billApi.setEnabled).mockResolvedValue(projectRecord.id);
  await render(
    <BillListPage
      appNumber="office"
      componentKey={listKey}
      active
      title={page.name}
      tabKey="list"
    />,
  );
  await settle();
  await settle();
  expect(billApi.tree).toHaveBeenCalledWith(revision, undefined, expect.anything());
  expect(button('删除')).toBeUndefined();
  expect(button('下推')).toBeUndefined();
  expect(button('停用')?.disabled).toBe(true);
  await selectNode(container);
  expect(billApi.listPage).toHaveBeenCalledWith(
    revision,
    expect.objectContaining({ treeNodeId: treeNode.id, includeChildren: true, includeNode: true }),
  );
  const check = [...container.querySelectorAll('label')].find(
    (element) => element.textContent === '包含本级',
  )!;
  await act(async () => check.click());
  await settle();
  expect(billApi.listPage).toHaveBeenLastCalledWith(
    revision,
    expect.objectContaining({ treeNodeId: treeNode.id, includeChildren: true, includeNode: false }),
  );
  await act(async () =>
    container.querySelector<HTMLInputElement>('tr[data-row-key] input[type="radio"]')!.click(),
  );
  expect(button('启用')?.disabled).toBe(true);
  expect(button('停用')?.disabled).toBe(false);
  await click('停用');
  await act(async () => {
    await confirm.mock.calls.at(-1)![0].onConfirm();
  });
  expect(billApi.setEnabled).toHaveBeenCalledWith(
    { ...revision, expectedOrgId: 'org' },
    projectRecord,
    false,
  );
  expect(client.getQueryState(labels.queryKey)?.isInvalidated).toBe(true);
  expect(client.getQueryState(billQueryKeys.definition(revision.objectKey))?.isInvalidated).toBe(
    false,
  );
});

it.each([false, true])(
  '分组资料引用打开后获取候选列，按分组包含下级过滤；多选 %s',
  async (multiple) => {
    const model = referenceDefinition();
    const fields = model.entities[0]!.fields;
    delete fields[1]!.rules;
    fields[2] = {
      id: 'applicant',
      key: 'applicant',
      name: '项目',
      type: multiple ? 'MULTI_REFERENCE' : 'REFERENCE',
      target: 'BILL',
      objectRef: { objectKey: 'demo.office.project', version: 1, properties: [] },
    };
    cacheDefinition({ ...published, definition: model });
    vi.mocked(billApi.referenceOptions).mockResolvedValue({
      ...projects,
      records: [{ ...project, properties: { ...project.properties, 'field:projectType': 'B' } }],
    });
    vi.mocked(billApi.tree).mockResolvedValue({
      ...tree,
      structure: 'GROUPED',
      columns: [
        { id: 'field:place', type: 'TEXT', name: '所在城市' },
        {
          id: 'field:projectType',
          type: 'ENUM',
          name: '项目类型',
          options: [{ value: 'B', label: '住宿', disabled: true }],
        },
      ],
    });
    await renderEditor(OperationType.ADDNEW);
    expect(billApi.tree).not.toHaveBeenCalled();
    await act(async () =>
      container.querySelector<HTMLButtonElement>('button[aria-label="选择项目"]')!.click(),
    );
    await settle();
    const dialog = document.querySelector('[role="dialog"]')!;
    expect(billApi.tree).toHaveBeenCalledWith(
      revision,
      { fieldId: 'applicant', list: false },
      expect.anything(),
    );
    expect(dialog.textContent).toContain('所在城市');
    expect(dialog.textContent).toContain('深圳');
    expect(dialog.textContent).toContain('住宿');
    expect(dialog.textContent).not.toContain('包含本级');
    await selectNode(dialog);
    const descendants = [...dialog.querySelectorAll('label')].find(
      (item) => item.textContent === '包含下级',
    );
    expect(descendants?.querySelector('input')?.disabled).toBe(true);
    const params = vi.mocked(billApi.referenceOptions).mock.calls.at(-1)![2];
    expect(params).toMatchObject({ treeNodeId: treeNode.id, includeChildren: true });
    expect(params).not.toHaveProperty('includeNode');
    const row = dialog.querySelector('tr[data-row-key="' + project.id + '"]')!;
    if (multiple) {
      await act(async () => row.querySelector<HTMLInputElement>('input[type="checkbox"]')!.click());
      const ok = [...dialog.querySelectorAll('button')].find(
        (element) => element.textContent?.replace(/\s/g, '') === '确定',
      )!;
      await act(async () => ok.click());
    } else {
      await act(async () => {
        row.dispatchEvent(new MouseEvent('dblclick', { bubbles: true }));
      });
    }
    await fill('values_subject', '项目报销');
    await click('保存');
    expect(billApi.save).toHaveBeenCalledWith(
      expect.objectContaining({
        values: expect.objectContaining({ applicant: multiple ? [project.id] : project.id }),
      }),
    );
  },
);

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
  expect(billApi.tree).toHaveBeenCalledWith(
    revision,
    { fieldId: 'applicant', list: false, filterValue: '深' },
    expect.anything(),
  );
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

it.each(['name', 'number', 'both'] as const)(
  '停用引用按 %s 保留原行标签，改动联动值后重新校验',
  async (display) => {
    const model = referenceDefinition();
    model.entities[0]!.fields[2]!.rules!.display = display;
    cacheDefinition({ ...published, definition: model });
    client.setQueryData(billQueryKeys.detail(revision, detail.id), {
      ...detail,
      values: { ...detail.values, subject: '深', applicant: project.id },
      labels: {
        'applicant.name': project.name,
        'applicant.number': project.number,
        'applicant.disabled': 'true',
        'applicant.field:place': '深圳',
      },
    });
    vi.mocked(billApi.referenceOptions).mockResolvedValue({ ...projects, records: [], total: 0 });
    await renderEditor(OperationType.EDIT);
    const title = {
      name: project.name,
      number: project.number,
      both: project.number + ' · ' + project.name,
    }[display];
    expect(input('values_applicant').value).toBe(title + '（已停用）');
    expect(billApi.referenceOptions).not.toHaveBeenCalled();
    await fill('values_subject', '北');
    await settle();
    expect(input('values_applicant').value).toBe('引用已失效');
    await fill('values_subject', '深');
    expect(input('values_applicant').value).toBe(title + '（已停用）');
    expect(input('values_reason').value).toBe('开会');
  },
);

it('编辑中跨页停用资料，激活时只刷新引用标签，保留未保存值和原始版本', async () => {
  const model = referenceDefinition();
  cacheDefinition({ ...published, definition: model });
  const prior = {
    ...detail,
    values: { ...detail.values, subject: '深', applicant: project.id },
    labels: {
      'applicant.name': project.name,
      'applicant.number': project.number,
      'applicant.field:place': '深圳',
    },
  };
  client.setQueryData(billQueryKeys.detail(revision, detail.id), prior);
  vi.mocked(billApi.referenceOptions).mockResolvedValue(projects);
  await renderEditor(OperationType.EDIT);
  await settle();
  await fill('values_reason', '手改');
  await renderEditor(OperationType.EDIT, false);
  vi.mocked(billApi.referenceOptions).mockResolvedValue({ ...projects, records: [], total: 0 });
  vi.mocked(billApi.detail).mockResolvedValue({
    ...prior,
    labels: { ...prior.labels, 'applicant.disabled': 'true' },
  });
  await act(async () => refreshEditQueries(client, masterDataRefreshKeys()));
  expect(billApi.detail).not.toHaveBeenCalled();
  await renderEditor(OperationType.EDIT);
  await settle();
  expect(input('values_applicant').value).toContain('试点项目（已停用）');
  expect(input('values_reason').value).toBe('手改');
  await click('保存');
  expect(billApi.save).toHaveBeenCalledWith(
    expect.objectContaining({
      version: prior.version,
      values: expect.objectContaining({ applicant: project.id, reason: '手改' }),
    }),
  );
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

it('百行相同来源按条件合并一次请求，换选后的结果与先前请求相互独立', async () => {
  const resolve = createReferenceResolver(revision);
  let release!: () => void;
  const first = new Promise<void>((done) => {
    release = done;
  });
  vi.mocked(billApi.referenceOptions).mockImplementation(
    async (_revision, _field, { filterValue, ids }) => {
      const { city } = filterValue as { city: string };
      if (city === '杭州') await first;
      const records = ids!.map((id) => ({ id, name: city + id })).reverse();
      return { ...projects, records, total: records.length };
    },
  );
  const rows = Array.from({ length: 100 }, (_, index) => String(index + 1));
  const pending = Promise.all(
    rows.map((id) => resolve('project', { city: '杭州', limit: '6000' }, [id])),
  );
  const changed = await resolve('project', { city: '上海', limit: '6000' }, ['52']);
  expect(changed[0]?.name).toBe('上海52');
  release();
  expect((await pending).map((items) => items[0]?.id)).toEqual(rows);
  expect(changed[0]?.name).toBe('上海52');
  expect(billApi.referenceOptions).toHaveBeenCalledTimes(2);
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

it.each([OperationType.ADDNEW, OperationType.EDIT])(
  '设计重新发布时保留旧版未保存的输入并禁止按新结构写入（%s）',
  async (mode) => {
    await renderEditor(mode);
    await fill('values_subject', '草稿');
    await act(async () => {
      // 发布回填可同步更改行版本，不能用新版详情覆盖正在编辑的旧单据。
      client.setQueryData(billQueryKeys.detail({ ...revision, publishedVersion: 5 }, detail.id), {
        ...detail,
        version: detail.version + 1,
        values: { ...detail.values, subject: '新版服务端值' },
      });
      cacheDefinition({ ...published, publishedVersion: 5 });
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
    expect(container.textContent).toContain('单据定义已有新版本');
    expect(input('values_subject').value).toBe('草稿');
    expect(button('保存')).toBeUndefined();
    expect(button('提交')).toBeUndefined();
    expect(billApi.save).not.toHaveBeenCalled();
    expect(billApi.submit).not.toHaveBeenCalled();
  },
);

it('当前窗口组织与定义组织不一致时阻断新增', async () => {
  cacheDefinition({ ...published, orgId: 'other' });
  await renderEditor(OperationType.ADDNEW);
  expect(container.textContent).toContain('当前组织已变化');
  expect(container.querySelector('.sm-edit-body')?.hasAttribute('inert')).toBe(true);
});

it('逐单预览保留未通过的原因，只对已通过单据发起提交', async () => {
  const operation = {
    id: 'fill',
    name: '补齐计划',
    operation: 'custom' as const,
    positions: ['list' as const],
    preview: true,
    batchMode: 'EACH' as const,
  };
  cacheDefinition({
    ...published,
    definition: { ...definition, commands: [operation] },
    permissions: [...published.permissions, 'command_fill'],
  });
  const failed = { ...detail, id: 'other', number: '另一单' };
  vi.mocked(billApi.listPage).mockResolvedValue({
    records: [detail, failed],
    total: 2,
    pageNum: 1,
    pageSize: 20,
  });
  const ready = {
    id: detail.id,
    success: true,
    message: '预览通过',
    changes: [{ entity: '计划', position: 1, field: '数量', value: '4', inserted: true }],
  };
  vi.mocked(billApi.previewAction).mockResolvedValue([
    ready,
    { id: failed.id, success: false, message: '交期缺失', changes: [] },
  ]);
  vi.mocked(billApi.executeBatch).mockResolvedValue([
    { ...ready, message: '已补齐', executionId: 'test-run' },
  ]);
  await render(
    <BillListPage
      appNumber="office"
      componentKey={listKey}
      active
      title={page.name}
      tabKey="list"
    />,
  );
  await settle();
  const selectAll = container.querySelector<HTMLInputElement>('thead input[type="checkbox"]');
  await act(async () => selectAll!.click());
  await click('补齐计划');
  expect(document.body.textContent).toContain('交期缺失');
  const confirmButton = [...document.body.querySelectorAll('button')].find(
    (element) => element.textContent?.replace(/\s/g, '') === '确认执行',
  );
  await act(async () => confirmButton!.click());
  await settle();
  expect(billApi.executeBatch).toHaveBeenCalledExactlyOnceWith(
    { ...revision, expectedOrgId: 'org' },
    [detail],
    operation,
  );
  expect(document.body.textContent).toContain('已补齐');
  expect(document.body.textContent).toContain('交期缺失');
});

it('行按钮只对点击行执行操作，列表工具栏未选择时不借用其他记录', async () => {
  const configured: BillDefinition = {
    ...definition,
    commands: [{ id: 'trim', name: '整理文本', operation: 'custom', positions: ['row', 'list'] }],
  };
  cacheDefinition({
    ...published,
    definition: configured,
    permissions: [...published.permissions, 'command_trim'],
  });
  const readonly = { ...detail, id: 'other', number: '另一单', rowActions: [] };
  vi.mocked(billApi.listPage).mockResolvedValue({
    records: [detail, readonly],
    total: 2,
    pageNum: 1,
    pageSize: 20,
  });
  vi.mocked(billApi.execute).mockResolvedValue(detail.id);
  await render(
    <BillListPage
      appNumber="office"
      componentKey={listKey}
      active
      title={page.name}
      tabKey="list"
    />,
  );
  await settle();
  const actions = Array.from(container.querySelectorAll('button')).filter(
    (item) => item.textContent === '整理文本',
  );
  expect(actions).toHaveLength(3);
  const editable = actions.filter((item) => !item.disabled);
  expect(editable).toHaveLength(1);
  await act(async () => editable[0]!.click());
  await act(async () => {
    await confirm.mock.calls.at(-1)![0].onConfirm();
  });
  expect(billApi.execute).toHaveBeenCalledExactlyOnceWith(
    { ...revision, expectedOrgId: 'org' },
    detail,
    'trim',
  );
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

const withFiles: BillDefinition = {
  ...definition,
  attachments,
  sourceLockedFields: ['subject'],
  numbering: {
    source: 'MANAGED',
    startValue: 7,
    scopeType: 'ORG',
    resetPeriod: 'NEVER',
    segments: [
      { sort: 1, segmentType: 'FIXED', value: 'TRIP', separator: '-' },
      { sort: 2, segmentType: 'SEQUENCE', length: 3, separator: '' },
    ],
  },
};

it('画布选中整单附件，不把示例当作真实附件', async () => {
  const select = vi.fn();
  await render(
    <Canvas
      definition={withFiles}
      index={designIndex(withFiles)}
      selected={attachmentArea}
      onDrag={vi.fn()}
      onPlace={vi.fn()}
      onSelect={select}
    />,
  );
  expect(input('number').value).toBe('TRIP-007');
  const sample = container.querySelector<HTMLElement>('.sm-business-attachment-name')!;
  expect(sample.textContent).toBe('示例材料.pdf');
  await act(async () => sample.click());
  expect(select).toHaveBeenCalledWith(attachmentArea);
  expect(button('上传附件')).toBeUndefined();
  expect(button('预览')).toBeUndefined();
  expect(button('下载')).toBeUndefined();
});

it('预览按规则显示示例编号，切换编辑模拟下推保护，新增仍可输入', async () => {
  const model = structuredClone(withFiles);
  model.plugins.push({
    id: 'clearSubject',
    key: 'clearValue',
    enabled: true,
    event: 'form.change',
    triggerId: 'reason',
    bindings: { target: 'subject' },
  });
  await render(<BillPreview definition={model} />);
  expect(input('number').value).toBe('TRIP-007');
  expect(container.textContent).toContain('示例材料.pdf');
  expect(button('下载')).toBeUndefined();
  expect(button('上传附件')).toBeUndefined();
  await fill('values_subject', '审批后生成');
  const modes = container.querySelectorAll<HTMLInputElement>('input[type="radio"]');
  await act(async () => modes[1]!.click());
  expect(input('values_subject').disabled).toBe(true);
  await fill('values_reason', '补录');
  expect(input('values_subject').value).toBe('审批后生成');
  expect(button('校验表单')?.disabled).toBe(false);
  await act(async () => modes[0]!.click());
  expect(input('values_subject').disabled).toBe(false);
  await fill('values_reason', '手工录入');
  expect(input('values_subject').value).toBe('');
  for (const method of Object.values(billApi)) expect(method).not.toHaveBeenCalled();
});

it('模拟下推草稿经过只读和列表再回编辑，保留空值且不重新执行新增初始化插件', async () => {
  const model = structuredClone(withFiles);
  model.plugins = [
    {
      id: 'initSubject',
      key: 'copyEmpty',
      enabled: true,
      event: 'form.init',
      bindings: { source: 'reason', target: 'subject' },
    },
  ];
  await render(<BillPreview definition={model} />);
  await fill('values_reason', '仅补录事由');
  const modes = container.querySelectorAll<HTMLInputElement>('input[type="radio"]');
  for (const index of [1, 2, 3, 1]) await act(async () => modes[index]!.click());
  expect(input('values_subject').disabled).toBe(true);
  expect(input('values_subject').value).toBe('');
  expect(input('values_reason').value).toBe('仅补录事由');
  expect(button('校验表单')?.disabled).toBe(false);
});

it('资料预览从空白新增切到编辑时补充锁定的编码，已有手填编码不覆盖', async () => {
  const model = newDefinition('demo.office', 'city', '城市', 't_demo_city', {
    structure: 'TREE',
    scope: 'GLOBAL',
  });
  await render(<BillPreview definition={model} />);
  const switchMode = async (index: number) =>
    act(async () =>
      container.querySelectorAll<HTMLInputElement>('input[type="radio"]')[index]!.click(),
    );
  await fill('values_name', '深圳');
  await switchMode(1);
  expect(input('number').disabled).toBe(true);
  expect(input('number').value).toBe('PREVIEW-001');
  await click('校验表单');
  expect(feedback.success).toHaveBeenCalledWith('表单校验通过');
  await switchMode(0);
  await fill('number', 'SZ');
  await switchMode(1);
  expect(input('number').value).toBe('SZ');
  for (const method of Object.values(billApi)) expect(method).not.toHaveBeenCalled();
});

function copyReferencePreview() {
  const model = referenceDefinition();
  const fields = model.entities[0]!.fields;
  const source = fields[2]!;
  source.rules = { display: 'number' };
  fields[3] = { ...source, id: 'flight', key: 'flight', name: '归属项目' };
  fields[1]!.rules!.defaultFieldId = 'flight';
  model.plugins = [
    {
      id: 'mirror',
      key: 'copyValue',
      event: 'form.change',
      enabled: true,
      bindings: { source: 'applicant', target: 'flight' },
    },
  ];
  return model;
}

async function chooseSamples(title: string, numbers: string[], multiple = false) {
  await act(async () =>
    container.querySelector<HTMLElement>('button[aria-label="选择' + title + '"]')!.click(),
  );
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  const dialog = document.querySelector('[role="dialog"]')!;
  for (const number of numbers) {
    const row = Array.from(dialog.querySelectorAll('tr')).find((entry) =>
      Array.from(entry.cells).some((cell) => cell.textContent === number),
    )!;
    await act(async () => {
      if (multiple) row.querySelector<HTMLInputElement>('input[type="checkbox"]')!.click();
      else row.dispatchEvent(new MouseEvent('dblclick', { bubbles: true }));
    });
  }
  if (multiple)
    await act(async () =>
      Array.from(dialog.querySelectorAll('button'))
        .find((item) => item.textContent?.replace(/\s/g, '') === '确定')!
        .click(),
    );
}

it('预览修改候选前提后立即标出失效项，恢复前提后保留原选值和手填快照', async () => {
  const model = referenceDefinition();
  model.entities[0]!.fields[2]!.rules = {
    selection: {
      base: {
        match: 'ALL',
        conditions: [{ attribute: 'number', operator: 'EQ', fieldId: 'subject' }],
      },
    },
    display: 'number',
  };
  await render(<BillPreview definition={model} />);
  await fill('values_subject', '001');
  await chooseSamples('项目', ['001']);
  await fill('values_reason', '手填目的地');
  await fill('values_subject', '002');
  expect(input('values_applicant').value).toBe('引用已失效');
  expect(container.textContent).toContain('不符合筛选条件');
  await fill('values_subject', '001');
  expect(input('values_applicant').value).toBe('001');
  expect(input('values_reason').value).toBe('手填目的地');
  expect(container.textContent).not.toContain('不符合筛选条件');
  for (const method of Object.values(billApi)) expect(method).not.toHaveBeenCalled();
});

it('预览改选规则示例时，同源引用按目标属性带出，清空后同步清除', async () => {
  const model = copyReferencePreview();
  const source = model.entities[0]!.fields[2]!;
  source.objectRef = { ...source.objectRef!, properties: [] };
  model.rules = [
    {
      id: 'priority',
      name: '特殊项目必填主题',
      enabled: true,
      targetId: 'subject',
      action: 'REQUIRED',
      stage: 'SUBMIT',
      match: 'ALL',
      conditions: [{ fieldId: 'applicant', property: 'number', operator: 'EQ', literal: 'HOTEL' }],
    },
  ];
  await render(<BillPreview definition={model} />);
  await chooseSamples('项目', ['001']);
  expect(input('values_reason').value).toBe('示例目的地');
  await chooseSamples('项目', ['HOTEL']);
  expect(input('values_flight').value).toBe('HOTEL');
  expect(input('values_reason').value).toBe('示例目的地（HOTEL）');
  await act(async () =>
    container.querySelector<HTMLButtonElement>('button[aria-label="清空选择"]')!.click(),
  );
  expect(input('values_flight').value).toBe('');
  expect(input('values_reason').value).toBe('');
  for (const method of Object.values(billApi)) expect(method).not.toHaveBeenCalled();
});

it.each(['BILL', 'USER'] as const)(
  '多选 %s 预览可满足选择下限，复制标识、切换列表和筛选时保留显示编码',
  async (target) => {
    const model = copyReferencePreview();
    const fields = model.entities[0]!.fields;
    fields[1]!.rules = {};
    fields[2]!.type = fields[3]!.type = 'MULTI_REFERENCE';
    if (target === 'USER') {
      for (const field of fields.slice(2, 4)) {
        field.target = target;
        delete field.objectRef;
      }
    }
    fields[2]!.rules = { display: 'number', minCount: 3 };
    model.listView = { ...listViewOf(model), common: ['flight'] };
    await render(<BillPreview definition={model} />);
    await fill('values_subject', '三项立项');
    await chooseSamples('项目', ['003', '001', '002'], true);
    await click('校验表单');
    expect(feedback.success).toHaveBeenCalledWith('表单校验通过');
    await act(async () =>
      container.querySelectorAll<HTMLInputElement>('input[type="radio"]')[3]!.click(),
    );
    const table = container.querySelector('[data-mode="list"]')!;
    expect(table.textContent).toContain('003、001、002');
    expect(table.textContent).not.toContain('preview-');
    await click('展开过滤');
    await chooseSamples('归属项目', ['003'], true);
    await click('收起过滤');
    expect(table.textContent).not.toContain('引用已失效');
    expect(table.textContent).toContain('归属项目：003');
    for (const method of Object.values(billApi)) expect(method).not.toHaveBeenCalled();
  },
);

it('设计预览共用表单和列表列，切换模式无需请求运行时接口', async () => {
  await render(<BillPreview definition={definition} />);
  expect(editButtonLabels()).toEqual(['保存', '提交']);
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
  const width = container.querySelector<HTMLInputElement>('input[aria-label="预览宽度"]')!;
  await act(async () => {
    width.dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
  });
  await act(async () => document.querySelector<HTMLElement>('[title="480 px"]')!.click());
  await click('载入示例');
  expect(container.querySelector('[data-mode="list"][data-width="480"]')).not.toBeNull();
  expect(container.textContent).toContain('示例申请人');
  await click('重置');
  expect(container.querySelector('[data-mode="add"][data-width="480"]')).not.toBeNull();
  expect(input('values_subject').value).toBe('');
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
