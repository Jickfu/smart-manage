// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { App, ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import * as extensions from '@/domain/common/registry/domainExtensions';
import { OperationType } from '@/domain/common/page/types';
import { useUserStore } from '@/stores/user';
import { useWorkbenchStore } from '@/stores/workbench';
import { appInfo, resetWorkbench } from '@/test/workbenchFixture';
import type { BillDefinition, PublishedBill } from './types';
import { billApi } from './api';
import { billQueryKeys } from './queryKeys';
import { listSources, listViewOf } from './listModel';
import { listSelectionInputs } from './listReferenceContext';
import { listRowKey, previewRows } from './listPreview';
import { sample } from './billSample';
import BillListPage from './BillListPage';
import BillTable from './BillTable';

const handlers = vi.hoisted(() => ({
  error: undefined as string | undefined,
  beforeQuery: vi.fn((params: unknown) => params),
  afterQuery: vi.fn(),
  selectionChanged: vi.fn(),
  beforeOpen: vi.fn(() => true),
  afterClose: vi.fn(),
}));
const feedback = vi.hoisted(() => ({ warning: vi.fn(), success: vi.fn() }));
vi.mock('./api', () => ({ billApi: { listPage: vi.fn(), referenceOptions: vi.fn() } }));
vi.mock('./useBillListHandlers', () => ({ useBillListHandlers: () => handlers }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => feedback,
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));

const base: BillDefinition = {
  objectKey: 'demo.office.request',
  name: '申请',
  entities: [
    {
      id: 'headId',
      key: 'head',
      name: '申请单',
      fields: [{ id: 'amount', name: '金额', key: 'amount', type: 'DECIMAL' }],
    },
  ],
  listFields: ['amount'],
  operations: ['save'],
  plugins: [],
  layout: { id: 'root', type: 'Flex' },
};
const definition: BillDefinition = {
  ...base,
  listView: {
    ...listViewOf(base),
    quick: ['sys:number'],
    common: ['sys:billStatus'],
    advanced: ['amount'],
    defaultFilters: [{ path: 'amount', operator: 'GE', values: ['0.01'] }],
    fixedFilters: [{ path: 'sys:billStatus', operator: 'IN', values: ['A'] }],
  },
};
const published: PublishedBill = {
  definition,
  orgId: 'org-1',
  publishedVersion: 1,
  permissions: ['listPage', 'detail'],
};
const record = sample(definition, '2026-01-01');
let host: HTMLDivElement;
let root: Root;
let client: QueryClient;
const tick = () => new Promise((resolve) => setTimeout(resolve, 0));
beforeEach(() => {
  installJsdomBrowserStubs();
  resetWorkbench();
  useWorkbenchStore
    .getState()
    .initWorkspace('office', { ...appInfo('office'), domainNumber: 'demo' });
  useUserStore.getState().setUserInfo({
    id: 'reader',
    currentOrgId: 'org-1',
    username: 'reader',
    name: '读者',
    themeColor: '',
    assignments: [],
    administrator: false,
    avatar: '',
  });
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  client.setQueryData(billQueryKeys.definition(definition.objectKey), published);
  vi.mocked(billApi.listPage).mockResolvedValue({
    total: 1,
    pageNum: 1,
    pageSize: 20,
    records: [record],
  });
});
afterEach(async () => {
  await act(async () => root.unmount());
  host.remove();
  client.clear();
  handlers.error = undefined;
  vi.clearAllMocks();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  useUserStore.getState().clearUser();
  sessionStorage.clear();
  resetWorkbench();
});
async function render(preview?: React.ReactNode) {
  await act(async () =>
    root.render(
      <ConfigProvider
        button={{ autoInsertSpace: false }}
        theme={{ zeroRuntime: true, token: { motion: false } }}
      >
        <QueryClientProvider client={client}>
          <App>
            {preview ?? (
              <BillListPage
                active
                appNumber="office"
                title={definition.name}
                componentKey="demo/office/request"
                tabKey="list"
              />
            )}
          </App>
        </QueryClientProvider>
      </ConfigProvider>,
    ),
  );
  await act(async () => {
    await tick();
  });
}
async function click(text: string) {
  const target = Array.from(document.querySelectorAll('button')).find(
    (button) => button.textContent === text,
  );
  await act(async () => target!.click());
}

it('已审核状态仅用于启用审批的单据，切换定义时不会污染普通单据的筛选项', () => {
  const workflow = listSources({ ...definition, workflowEnabled: true });
  expect(workflow.get('sys:billStatus')?.field.options?.map((item) => item.label)).toEqual([
    '暂存',
    '已提交',
    '已审核',
  ]);
  expect(
    listSources(definition)
      .get('sys:billStatus')
      ?.field.options?.map((item) => item.label),
  ).toEqual(['暂存', '已提交']);
});

it('列表仅开放所选引用属性，单选与多选按原顺序显示，缺少权限时不显示内部标识', async () => {
  const model = structuredClone(base);
  const objectRef = {
    objectKey: 'demo.office.project',
    version: 3,
    properties: [
      { id: 'field:place', name: '目的地', type: 'TEXT' },
      { id: 'bizDate', name: '业务日期', type: 'DATE' },
    ],
  };
  model.entities[0]!.fields = [
    { id: 'one', key: 'project', name: '项目', type: 'REFERENCE', target: 'BILL', objectRef },
    {
      id: 'many',
      key: 'projects',
      name: '关联项目',
      type: 'MULTI_REFERENCE',
      target: 'BILL',
      objectRef,
    },
  ];
  model.listView = {
    ...listViewOf(base),
    columns: [
      { id: 'number', path: 'sys:number', link: true },
      { id: 'place', path: 'one.field:place' },
      { id: 'date', path: 'many.bizDate' },
    ],
  };
  const sources = listSources(model);
  expect(sources.get('one.field:place')?.name).toBe('项目 · 目的地');
  expect(sources.has('one.id')).toBe(false);
  expect(sources.has('many.field:secret')).toBe(false);
  const preview = {
    ...sample(model, '2026-01-02'),
    values: { project: '401', projects: ['303', '302', '301'] },
    labels: {
      'project.field:place': '上海',
      'projects.301.bizDate': '2026-02-01',
      'projects.303.bizDate': '2026-04-01',
    },
  };
  await render(<BillTable definition={model} preview={preview} />);
  expect(host.textContent).toContain('上海');
  expect(host.textContent).toContain('2026-04-01、2026-02-01');
  expect(host.textContent).not.toContain('302');
  expect(billApi.referenceOptions).not.toHaveBeenCalled();
});

it('发布默认降序的列点击后可升序，再次点击恢复默认降序', async () => {
  const model = {
    ...definition,
    listView: { ...definition.listView!, sortId: 'number', sortOrder: 'DESC' },
  };
  client.setQueryData(billQueryKeys.definition(model.objectKey), {
    ...published,
    definition: model,
  });
  await render();
  const header = () =>
    Array.from(host.querySelectorAll('th')).find((cell) => cell.textContent === '编码')!;
  expect(header().getAttribute('aria-sort')).toBe('descending');
  await act(async () => header().click());
  expect(header().getAttribute('aria-sort')).toBe('ascending');
  expect(vi.mocked(billApi.listPage).mock.calls.at(-1)?.[1]).toMatchObject({
    sortField: 'col:number',
    sortOrder: 'ASC',
  });
  await act(async () => header().click());
  expect(header().getAttribute('aria-sort')).toBe('descending');
});

const detailModel: BillDefinition = {
  ...base,
  entities: [
    ...base.entities,
    {
      id: 'entry',
      key: 'cost',
      name: '明细',
      fields: [
        { id: 'line', key: 'line', name: '行号', type: 'INTEGER' },
        { id: 'description', key: 'description', name: '说明', type: 'TEXT' },
      ],
    },
  ],
  listView: {
    ...listViewOf(base),
    detailId: 'entry',
    columns: [
      { id: 'line', path: 'line', sortable: true },
      { id: 'number', path: 'sys:number', link: true },
    ],
    advanced: ['amount'],
    defaultFilters: [{ path: 'amount', operator: 'GE', values: ['0'] }],
  },
};

it('按整单去重并允许多选进入下推，联查只限单张，混选或非暂存状态禁止删除', async () => {
  client.setQueryData(billQueryKeys.definition(detailModel.objectKey), {
    ...published,
    definition: { ...detailModel, operations: ['delete'] },
    permissions: ['listPage', 'detail', 'delete'],
  });
  const line = (id: string) => ({
    ...record,
    id: 'first',
    billStatus: 'B',
    entries: { cost: [{ id, values: { line: id } }] },
  });
  vi.mocked(billApi.listPage).mockResolvedValue({
    total: 3,
    pageNum: 1,
    pageSize: 20,
    records: [line('1'), line('2'), { ...record, id: 'draft', entries: { cost: [] } }],
  });
  await render();
  const button = (label: string) =>
    Array.from(host.querySelectorAll('button')).find((element) => element.textContent === label)!;
  const check = (id: string) =>
    act(async () =>
      host.querySelector<HTMLInputElement>('tr[data-row-key="' + id + '"] input')!.click(),
    );
  expect(button('下推').disabled).toBe(true);
  await check('first:1');
  await check('first:2');
  expect(button('下推').disabled).toBe(false);
  expect(button('上下游').disabled).toBe(false);
  expect(button('删除').disabled).toBe(true);
  await check('draft');
  // 多张源单可以进入规则选择，状态及行条件由发布规则判定。
  expect(button('下推').disabled).toBe(false);
  expect(button('上下游').disabled).toBe(true);
  expect(button('删除').disabled).toBe(true);
  await check('first:1');
  await check('first:2');
  expect(button('删除').disabled).toBe(false);
});

it('同页暂存单按行决定编辑权限，选入没有删除范围的记录时不允许整批删除', async () => {
  client.setQueryData(billQueryKeys.definition(definition.objectKey), {
    ...published,
    definition: { ...definition, operations: ['save', 'delete'] },
    permissions: ['listPage', 'detail', 'save', 'delete'],
  });
  vi.mocked(billApi.listPage).mockResolvedValue({
    total: 2,
    pageNum: 1,
    pageSize: 20,
    records: [
      {
        ...record,
        id: 'local',
        number: 'LOCAL',
        billStatus: 'A',
        rowActions: ['save', 'delete', 'push'],
      },
      { ...record, id: 'remote', number: 'REMOTE', billStatus: 'A', rowActions: [] },
    ],
  });
  await render();
  const button = (label: string) =>
    Array.from(host.querySelectorAll('button')).find((element) => element.textContent === label)!;
  const check = (id: string) =>
    act(async () =>
      host.querySelector<HTMLInputElement>('tr[data-row-key="' + id + '"] input')!.click(),
    );
  await check('local');
  expect(button('删除').disabled).toBe(false);
  expect(button('下推').disabled).toBe(false);
  await check('remote');
  expect(button('删除').disabled).toBe(true);
  await check('local');
  expect(button('下推').disabled).toBe(true);
  expect(button('上下游').disabled).toBe(false);
  const current = () => useWorkbenchStore.getState().workspaces.office!.contentTabs.at(-1)!;
  await click('REMOTE');
  expect(current()).toMatchObject({ billId: 'remote', operationType: OperationType.VIEW });
  await click('LOCAL');
  expect(current()).toMatchObject({ billId: 'local', operationType: OperationType.EDIT });
});

it('审批退回的暂存单保留历史入口，不能再按普通暂存单删除', async () => {
  vi.spyOn(extensions, 'getDomainViewActions').mockReturnValue([
    { key: 'rounds', label: '审批轮次', dialog: true },
  ]);
  client.setQueryData(billQueryKeys.definition(detailModel.objectKey), {
    ...published,
    definition: { ...detailModel, operations: ['save', 'submit', 'delete'], workflowEnabled: true },
    permissions: ['listPage', 'detail', 'delete'],
  });
  vi.mocked(billApi.listPage).mockResolvedValue({
    total: 1,
    pageNum: 1,
    pageSize: 20,
    records: [
      {
        ...record,
        id: 'returned',
        currentInstanceId: '32',
        billStatus: 'A',
        entries: { cost: [] },
      },
    ],
  });
  await render();
  const button = (label: string) =>
    Array.from(host.querySelectorAll('button')).find((element) => element.textContent === label)!;
  expect(button('审批轮次').disabled).toBe(true);
  await act(async () =>
    host.querySelector<HTMLInputElement>('tr[data-row-key="returned"] input')!.click(),
  );
  expect(button('审批轮次').disabled).toBe(false);
  expect(button('删除').disabled).toBe(true);
});

it('按明细展开保留空单，按单号可以打开详情，明细条件只匹配真实分录', async () => {
  const sources = listSources(detailModel);
  const view = listViewOf(detailModel);
  const empty = { ...record, entries: { cost: [] } };
  const found = previewRows(empty, view, sources, 'cost', record.number, []);
  expect(found).toHaveLength(1);
  expect(found[0]?.entries.cost).toEqual([]);
  expect(listRowKey(found[0]!, 'cost')).toBe(record.id);
  const filtered = {
    ...view,
    fixedFilters: [{ path: 'description', operator: 'EMPTY', values: [] }],
  };
  expect(previewRows(empty, filtered, sources, 'cost', '', [])).toEqual([]);
  const actual = { ...record, entries: { cost: [{ id: '17', values: { description: '' } }] } };
  const matched = previewRows(actual, filtered, sources, 'cost', '', []);
  expect(matched.map((row) => listRowKey(row, 'cost'))).toEqual([record.id + ':17']);

  client.setQueryData(billQueryKeys.definition(detailModel.objectKey), {
    ...published,
    definition: detailModel,
  });
  vi.mocked(billApi.listPage).mockResolvedValue({
    total: 1,
    pageNum: 1,
    pageSize: 20,
    records: [empty],
  });
  await render();
  await click(record.number);
  expect(handlers.beforeOpen).toHaveBeenCalledWith(empty);
  expect(
    useWorkbenchStore
      .getState()
      .workspaces.office?.contentTabs.some((tab) => tab.billId === record.id),
  ).toBe(true);
});

it('唯一详情入口设在明细列时，无分录的单据仍可打开', async () => {
  const view = listViewOf(detailModel);
  const model = {
    ...detailModel,
    listView: {
      ...view,
      columns: view.columns.map((column) => ({ ...column, link: column.path === 'line' })),
    },
  };
  const onPreviewAction = vi.fn();
  await render(
    <BillTable
      definition={model}
      preview={{ ...record, entries: { cost: [] } }}
      onPreviewAction={onPreviewAction}
    />,
  );
  await click('查看详情');
  expect(onPreviewAction).toHaveBeenCalledWith('detail');
  expect(billApi.listPage).not.toHaveBeenCalled();
});

it('明细预览翻页后切换排序、快捷搜索和筛选条件都会回到首页', async () => {
  const rows = Array.from({ length: 24 }, (_item, index) => ({
    id: String(index + 1),
    values: { line: String(index + 1) },
  }));
  await render(
    <BillTable definition={detailModel} preview={{ ...record, entries: { cost: rows } }} />,
  );
  const displayed = () =>
    host.querySelector('tbody tr[data-row-key]')?.getAttribute('data-row-key');
  const pageTwo = async () => {
    const page = host.querySelector<HTMLElement>('[title="2"] [role="button"]');
    await act(async () => page!.click());
    expect(displayed()).toBe('preview:21');
  };
  await pageTwo();
  await act(async () =>
    Array.from(host.querySelectorAll('th'))
      .find((cell) => cell.textContent === '明细 · 行号')!
      .click(),
  );
  expect(displayed()).toBe('preview:1');
  await pageTwo();
  await act(async () =>
    host.querySelector<HTMLButtonElement>('.sm-list-filter-search button')!.click(),
  );
  expect(displayed()).toBe('preview:1');
  await pageTwo();
  await act(async () =>
    host.querySelector<HTMLElement>('.sm-list-filter-summary-tag [role="button"]')!.click(),
  );
  expect(displayed()).toBe('preview:1');
  expect(billApi.listPage).not.toHaveBeenCalled();
});
it('缺失列表处理器时阻止查询，插件否决详情时给出提示', async () => {
  handlers.error = '列表界面插件未部署';
  await render();
  expect(host.textContent).toContain(handlers.error);
  expect(billApi.listPage).not.toHaveBeenCalled();
  handlers.error = undefined;
  await render();
  handlers.beforeOpen.mockReturnValueOnce(false);
  await click(record.number);
  expect(feedback.warning).toHaveBeenCalledWith('列表界面插件已阻止打开该单据');
  expect(useWorkbenchStore.getState().workspaces.office?.contentTabs).toHaveLength(1);
  expect(handlers.afterQuery).toHaveBeenCalledTimes(1);
});

it('插件异常后阻止页面继续执行命令', async () => {
  handlers.afterQuery.mockImplementationOnce(() => {
    throw new Error('测试错误');
  });
  await render();
  expect(host.textContent).toContain('列表界面插件执行失败（查询后）');
  expect(host.textContent).not.toContain(record.number);
});

it('引用候选仅接收单头和当前明细的唯一等值，保留否与零，引用只传标识', () => {
  const model = structuredClone(detailModel);
  const header = model.entities[0]!;
  const detail = model.entities[1]!;
  header.fields.push(
    { id: 'flag', name: '紧急', key: 'urgent', type: 'BOOLEAN' },
    { id: 'owner', name: '申请人', key: 'applicant', type: 'USER' },
  );
  detail.fields.push({
    id: 'reviewer',
    name: '审核人',
    key: 'reviewer',
    type: 'USER',
    rules: {
      selectionForList: true,
      selectionInputs: { amount: true, flag: true, owner: true, line: true },
    },
  });
  model.listView!.columns[0]!.filterable = true;
  const source = listSources(model).get('reviewer')!;
  const filters = [
    { path: 'amount', operator: 'EQ', values: ['0'] },
    { path: 'flag', operator: 'IN', values: ['false'] },
    { path: 'owner', operator: 'IN', values: ['721'] },
    { path: 'col:line', operator: 'EQ', values: ['2'] },
    { path: 'owner.number', operator: 'EQ', values: ['A01'] },
  ];
  expect(listSelectionInputs({ definition: model, filters }, source, false)).toEqual({
    amount: '0',
    flag: false,
    owner: '721',
    line: '2',
  });
  filters.push({ path: 'amount', operator: 'EQ', values: ['10'] });
  filters[2]!.values = ['710', '721'];
  model.listView!.detailId = null;
  // 未展开时表头代表首行，不能作为当前行。冲突或多值也无法唯一确定。
  expect(listSelectionInputs({ definition: model, filters }, source, false)).toEqual({
    flag: false,
  });
  source.field.rules = {
    selection: {
      applyToList: true,
      base: { match: 'ALL', conditions: [{ attribute: 'id', operator: 'EQ', fieldId: 'owner' }] },
    },
  };
  filters[2]!.values = ['preview'];
  expect(listSelectionInputs({ definition: model, filters }, source, true)).toEqual({
    owner: 'preview',
  });
  source.field.rules.selection!.applyToList = false;
  expect(listSelectionInputs({ definition: model, filters }, source, true)).toBeUndefined();
});

it('常用查询选择引用时使用方案里的等值条件，清空后不复用原上下文', async () => {
  const model = structuredClone(definition);
  model.entities[0]!.fields.push(
    { id: 'city', name: '城市', key: 'destination', type: 'TEXT' },
    {
      id: 'person',
      name: '申请人',
      key: 'applicant',
      type: 'USER',
      rules: { selectionForList: true, selectionInputs: { city: true } },
    },
  );
  model.listView = {
    ...model.listView!,
    common: ['person'],
    advanced: ['city'],
    defaultFilters: [{ path: 'city', operator: 'EQ', values: ['上海'] }],
  };
  client.setQueryData(billQueryKeys.definition(model.objectKey), {
    ...published,
    definition: model,
  });
  vi.mocked(billApi.referenceOptions).mockResolvedValue({
    total: 0,
    records: [],
    pageNum: 1,
    pageSize: 20,
  });
  await render();
  await click('展开过滤');
  const selector = () => host.querySelector<HTMLButtonElement>('button[aria-label="选择申请人"]')!;
  await act(async () => {
    selector().click();
    await tick();
  });
  expect(billApi.referenceOptions).toHaveBeenCalledWith(
    expect.objectContaining({ objectKey: model.objectKey, publishedVersion: 1 }),
    'person',
    expect.objectContaining({ scope: 'LIST', filterValue: { city: '上海' } }),
  );
  await click('取消');
  await click('方案查询');
  await click('清空');
  await click('查询');
  expect(selector().disabled).toBe(true);
});

it('多选引用按当前版本和可见范围批量回显，摘要按条件中原有顺序显示名称', async () => {
  const source = definition.entities[0]!;
  const model: BillDefinition = {
    ...definition,
    entities: [
      {
        ...source,
        fields: [
          ...source.fields,
          {
            id: 'people',
            key: 'people',
            name: '同行人员',
            target: 'USER',
            type: 'MULTI_REFERENCE',
          },
        ],
      },
    ],
    listView: {
      ...definition.listView!,
      common: ['people'],
      defaultFilters: [{ path: 'people', operator: 'ALL', values: ['50439', '50438'] }],
    },
  };
  client.setQueryData(billQueryKeys.definition(model.objectKey), {
    ...published,
    definition: model,
  });
  vi.mocked(billApi.referenceOptions).mockResolvedValue({
    total: 2,
    pageNum: 1,
    pageSize: 100,
    records: [
      { id: '50438', number: '01', name: '张三' },
      { id: '50439', number: '02', name: '李四' },
    ],
  });
  await render();
  expect(vi.mocked(billApi.referenceOptions)).toHaveBeenCalledWith(
    { objectKey: model.objectKey, publishedVersion: 1 },
    'people',
    { scope: 'LIST', ids: ['50439', '50438'], pageNum: 1, pageSize: 100 },
  );
  expect(host.textContent).toContain('同行人员（全部）：李四、张三');
  expect(host.textContent).not.toContain('50438');
  await click('展开过滤');
  expect(vi.mocked(billApi.referenceOptions)).toHaveBeenCalledTimes(1);
});

it('发送可清除的默认条件，个人方案隔离当前组织和版本，不写入发布定义', async () => {
  await render();
  const params = vi.mocked(billApi.listPage).mock.calls[0]![1];
  expect(JSON.parse(params.filters!)).toEqual([
    { type: 'number', field: 'amount', operator: 'GE', value: '0.01' },
  ]);
  await click('方案查询');
  const name = document.querySelector<HTMLInputElement>('input[aria-label="方案名称"]')!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(name, '有金额');
    name.dispatchEvent(new Event('input', { bubbles: true }));
  });
  await click('保存方案');
  expect(sessionStorage.getItem('sm-bill-plans:reader:org-1:demo.office.request:1')).toContain(
    '有金额',
  );
  expect(sessionStorage.getItem('sm-bill-plans:reader:org-1:demo.office.request:2')).toBeNull();
  await click('清空');
  await click('查询');
  expect(vi.mocked(billApi.listPage).mock.calls.at(-1)?.[1].filters).toBeUndefined();
  expect(definition.listView?.defaultFilters).toHaveLength(1);
});
