// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { App, ConfigProvider } from 'antd';
import { act, type ReactNode } from 'react';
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
