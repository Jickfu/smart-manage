// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { App, ConfigProvider, Form, type FormInstance } from 'antd';
import { act, createRef, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { OperationConfirmProvider } from '@/domain/common/component/OperationConfirmProvider';
import { OperationType } from '@/domain/common/page/types';
import { useUserStore } from '@/stores/user';
import { useWorkbenchStore } from '@/stores/workbench';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { appInfo, resetWorkbench } from '@/test/workbenchFixture';
import Canvas from '../billDesign/Canvas';
import { designIndex } from '../billDesign/model';
import BillEditPage from './BillEditPage';
import BillPreview from './BillPreview';
import { BillLayout } from './BillLayout';
import { BillEventContext, type BillControlEvent } from './billEventContext';
import { allocationHint } from './useEntryLinks';
import { billQueryKeys } from './queryKeys';
import type { BillDefinition, PublishedBill } from './types';

function expense(...tables: string[]): BillDefinition {
  return {
    objectKey: 'demo.office.expense',
    name: '费用报销',
    entities: [
      { id: 'header', key: 'head', name: '单头', fields: [] },
      ...tables.map((key) => ({
        id: key,
        key,
        name: key === 'items' ? '费用明细' : '行程明细',
        fields: [{ id: key + 'Note', key: 'note', name: '说明', type: 'TEXT' as const }],
      })),
    ],
    layout: {
      id: 'root',
      type: 'Flex',
      children: [
        {
          id: 'detail',
          type: 'Card',
          title: '费用明细',
          defaultCollapsed: true,
          children: [
            {
              id: 'group',
              type: 'Flex',
              children: tables.map((key) => ({
                id: key + 'Table',
                type: 'EntryTable',
                entityId: key,
                children: [{ id: key + 'Input', type: 'Field', fieldId: key + 'Note' }],
              })),
            },
          ],
        },
      ],
    },
    listFields: [],
    operations: ['save'],
    plugins: [],
  };
}

let host: HTMLElement;
let root: Root;
let client: QueryClient;

beforeEach(() => {
  installJsdomBrowserStubs();
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
});
afterEach(async () => {
  await act(async () => root.unmount());
  host.remove();
  client.clear();
  useUserStore.getState().clearUser();
  resetWorkbench();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

async function show(component: ReactNode) {
  await act(async () =>
    root.render(
      <ConfigProvider
        theme={{ zeroRuntime: true, token: { motion: false } }}
        button={{ autoInsertSpace: false }}
      >
        <App>
          <OperationConfirmProvider>
            <QueryClientProvider client={client}>{component}</QueryClientProvider>
          </OperationConfirmProvider>
        </App>
      </ConfigProvider>,
    ),
  );
  return host.querySelector<HTMLElement>('[data-edit-section="card-detail"]')!;
}

const actions = (scope: Element) => [
  ...scope.querySelectorAll<HTMLElement>('.sm-bill-entry-actions'),
];
const notes = (scope: Element) => [
  ...scope.querySelectorAll<HTMLInputElement>('input[id$="_values_note"]'),
];
const click = async (element: HTMLElement) => act(async () => element.click());
const toggle = (card: Element) =>
  click(card.querySelector<HTMLButtonElement>('button.sm-edit-collapse-title')!);
function command(bar: Element, label: string) {
  return [...bar.querySelectorAll('button')].find((item) => item.textContent === label)!;
}
function header(card: Element) {
  const bars = actions(card);
  expect(bars).toHaveLength(1);
  expect(bars[0]!.closest('.sm-bill-control')).toBeNull();
  return bars[0]!;
}

it('画布展开默认收起的分录卡片，标题操作只展示，不接受焦点和点击', async () => {
  const definition = expense('items');
  const card = await show(
    <Canvas
      definition={definition}
      index={designIndex(definition)}
      selected="detail"
      onDrag={vi.fn()}
      onPlace={vi.fn()}
      onSelect={vi.fn()}
    />,
  );
  // jsdom 不实现浏览器对 inert 子树的命中测试，检查实际渲染的交互边界。
  expect(command(header(card), '新增').closest('[inert]')).not.toBeNull();
  expect(card.querySelector('.sm-editable-detail-table')).not.toBeNull();
});

it('预览收起时已注册明细，展开、切换只读、再次编辑后保留当前行及勾选', async () => {
  const card = await show(<BillPreview definition={expense('items')} initialMode="edit" />);
  expect(actions(card)).toHaveLength(0);
  const original = notes(card)[0]!.value;
  expect(original).toBeTruthy();
  await toggle(card);
  expect(header(card).hasAttribute('inert')).toBe(false);
  await click(command(header(card), '新增'));
  expect(notes(card)).toHaveLength(2);
  await click(notes(card)[0]!);
  await click(command(header(card), '下移'));
  await toggle(card);
  expect(actions(card)).toHaveLength(0);
  await toggle(card);
  expect(command(header(card), '上移').disabled).toBe(false);
  const mode = (label: string) =>
    click([...host.querySelectorAll('label')].find((item) => item.textContent === label)!);
  await mode('只读');
  expect(actions(card)).toHaveLength(0);
  expect(notes(card)[1]!.disabled).toBe(true);
  await mode('编辑');
  expect(notes(card).map((item) => item.value)).toEqual(['', original]);
  expect(
    notes(card).map(
      (item) =>
        item.closest('tr')!.querySelector<HTMLInputElement>('input[type="checkbox"]')!.checked,
    ),
  ).toEqual([false, true]);
  await click(command(header(card), '删除'));
  expect(notes(card).map((item) => item.value)).toEqual(['']);
  expect(card.querySelector('.sm-bill-panel-header')?.textContent ?? '').not.toContain('费用明细');
});

it('编辑页展开单表卡片后，在标题栏增删行不会触发卡片折叠', async () => {
  const definition = expense('items');
  const componentKey = 'demo/office/expense/edit';
  resetWorkbench();
  const store = useWorkbenchStore.getState();
  store.initWorkspace('office', { ...appInfo('office'), domainNumber: 'demo' });
  store.openAddNewTab('office', componentKey, undefined, {
    objectKey: definition.objectKey,
    name: definition.name,
  });
  const tab = useWorkbenchStore.getState().workspaces.office!.contentTabs.at(-1)!;
  useUserStore.getState().setUserInfo({
    id: 'user',
    currentOrgId: 'org',
    username: 'test',
    name: '测试',
    themeColor: '',
    assignments: [],
    administrator: false,
    avatar: '',
  });
  client.setQueryData<PublishedBill>(billQueryKeys.definition(definition.objectKey), {
    orgId: 'org',
    publishedVersion: 1,
    definition,
    permissions: ['listPage', 'detail', 'save'],
  });
  const card = await show(
    <BillEditPage
      active
      appNumber="office"
      componentKey={componentKey}
      title={tab.label}
      tabKey={tab.key}
      operationType={OperationType.ADDNEW}
    />,
  );
  expect(actions(card)).toHaveLength(0);
  await toggle(card);
  await click(command(header(card), '新增'));
  expect(notes(card)).toHaveLength(1);
  await click(notes(card)[0]!);
  await click(command(header(card), '删除'));
  expect(notes(card)).toHaveLength(0);
  expect(command(header(card), '新增').disabled).toBe(false);
});

it('父行切换和移动后子行仍跟随原行，复制父行不带子行', async () => {
  const definition = expense('items', 'routes');
  definition.entities[2]!.parentEntryId = 'items';
  definition.layout.children![0]!.defaultCollapsed = false;
  const card = await show(<BillPreview definition={definition} />);
  const [parentBar, childBar] = actions(card);
  const parents = parentBar!.closest('.sm-bill-control')!;
  const children = childBar!.closest('.sm-bill-control')!;
  const active = () => notes(children).filter((item) => !item.closest('tr')!.hidden);
  expect(command(childBar!, '新增').disabled).toBe(true);
  await click(command(parentBar!, '新增'));
  await click(command(childBar!, '新增'));
  expect(active()).toHaveLength(1);
  await click(notes(parents)[0]!);
  expect(command(parentBar!, '删除').disabled).toBe(true);
  await click(command(parentBar!, '仅复制父行'));
  await click(notes(parents)[1]!);
  expect(active()).toHaveLength(0);
  await click(command(parentBar!, '上移'));
  expect(active()).toHaveLength(0);
  await click(notes(parents)[1]!);
  expect(active()).toHaveLength(1);
  expect(command(parentBar!, '删除').disabled).toBe(true);
});

it('连同子行复制先整体检查，再生成新键并保留原行未保存的输入及错误', async () => {
  const definition = expense('items', 'routes');
  definition.entities[2]!.parentEntryId = 'items';
  const form = createRef<FormInstance>();
  const entries = {
    items: [{ id: '10', source: '原申请', values: { note: '出差' } }],
    routes: [{ id: '20', parentRowId: '10', values: { note: '已保存' } }],
  };
  let reject = true;
  const notify = vi.fn(
    (event: BillControlEvent) =>
      !(reject && event.triggerId === 'routes' && event.event === 'form.beforeCopyRow'),
  );
  await show(
    <Form ref={form} initialValues={{ entries }}>
      <BillEventContext.Provider value={notify}>
        <BillLayout
          definition={definition}
          control={definition.layout}
          editable
          entryLists={new Map()}
        />
      </BillEventContext.Provider>
    </Form>,
  );
  const [parentBar, childBar] = actions(host);
  const parents = parentBar!.closest('.sm-bill-control')!;
  const children = childBar!.closest('.sm-bill-control')!;
  const name = ['entries', 'routes', 0, 'values', 'note'];
  await act(async () => {
    form.current!.setFields([{ name, value: '待确认', errors: ['需更正'] }]);
  });
  await click(notes(parents)[0]!);
  await click(command(parentBar!, '连同子行复制'));
  expect(notes(parents)).toHaveLength(1);
  expect(notes(children)).toHaveLength(1);
  expect(notify.mock.calls.map(([event]) => event.triggerId)).toEqual(['items', 'routes']);
  reject = false;
  notify.mockClear();
  await click(command(parentBar!, '连同子行复制'));
  expect(
    notify.mock.calls.map(([event]) => [event.triggerId, event.event, event.rowIndex]),
  ).toEqual([
    ['items', 'form.beforeCopyRow', 0],
    ['routes', 'form.beforeCopyRow', 0],
    ['items', 'form.afterCopyRow', 1],
    ['routes', 'form.afterCopyRow', 1],
  ]);
  const copied = form.current!.getFieldValue(['entries', 'items', 1]);
  const plan = form.current!.getFieldValue(['entries', 'routes', 1]);
  expect(copied).toEqual({ clientKey: expect.any(String), values: { note: '出差' } });
  expect(plan).toEqual({
    clientKey: expect.any(String),
    parentRowKey: copied.clientKey,
    values: { note: '待确认' },
  });
  expect(plan.clientKey).not.toEqual(copied.clientKey);
  await click(notes(parents)[1]!);
  expect(notes(children)[0]!.closest('tr')!.hidden).toBe(true);
  expect(notes(children)[1]!.closest('tr')!.hidden).toBe(false);
  await click(notes(parents)[0]!);
  expect(notes(children)[0]!.value).toBe('待确认');
  expect(form.current!.getFieldError(name)).toEqual(['需更正']);
  expect(form.current!.getFieldError(['entries', 'routes', 1, 'values', 'note'])).toEqual([]);
});

it('分配提示按十进制精度核对剩余量、超量和无效数量', () => {
  const plans = (...values: string[]) => values.map((quantity) => ({ values: { quantity } }));
  expect(allocationHint([], 'quantity', '0.300001')).toContain('待分配 0.300001');
  expect(allocationHint(plans('0.1', '0.2'), 'quantity', '0.300001')).toBe(
    '已分配 0.300000 / 0.300001 · 待分配 0.000001',
  );
  expect(allocationHint(plans('0.1', '0.2'), 'quantity', '0.3')).toContain('已分配完毕');
  expect(allocationHint(plans('0.300001'), 'quantity', '0.3')).toContain('超出 0.000001');
  expect(allocationHint(plans('0', '1'), 'quantity', '1')).toContain('核对子行数量');
  expect(allocationHint(plans('1'), 'quantity', '')).toContain('核对父行数量');
});

it('混排分录的标题和操作区留在各自表格旁，增删互不影响', async () => {
  const card = await show(<BillPreview definition={expense('items', 'routes')} />);
  await toggle(card);
  const bars = actions(card);
  expect(bars).toHaveLength(2);
  const first = bars[0]!.closest('.sm-bill-control')!;
  const second = bars[1]!.closest('.sm-bill-control')!;
  expect(first).not.toBe(second);
  expect(first.querySelector('.sm-bill-panel-header')?.textContent).toContain('费用明细');
  expect(second.querySelector('.sm-bill-panel-header')?.textContent).toContain('行程明细');
  await click(command(bars[1]!, '新增'));
  expect(notes(first)).toHaveLength(0);
  expect(notes(second)[0]!.id).toContain('routes_0_values_note');
  await click(notes(second)[0]!);
  expect(command(bars[0]!, '删除').disabled).toBe(true);
  await click(command(bars[1]!, '删除'));
  expect(notes(second)).toHaveLength(0);
});
