// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import { useUserStore } from '@/stores/user';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import BillObjectListPage from './BillObjectListPage';
import { billObjectApi } from './api';
import { billObjectAccess } from './permissions';
import { billObjectKeys } from './queryKeys';
import type { BillObjectDetail, BillObjectField, BillObjectSummary } from './types';

const leave: BillObjectSummary = {
  objectKey: 'demo.office.leave',
  domain: 'demo',
  domainName: '演示领域',
  app: 'office',
  appName: '办公样板',
  name: '请假申请',
  version: 2,
  definitionSource: 'CODE',
  operations: ['QUERY', 'READ', 'CREATE_DRAFT'],
};
const travel: BillObjectSummary = {
  ...leave,
  objectKey: 'demo.office.travel',
  name: '出差申请',
  definitionSource: 'METADATA',
  operations: ['QUERY', 'READ', 'CREATE_DRAFT', 'PREPARE_DRAFT', 'REFERENCE'],
};
const applicant: BillObjectField = {
  id: 'applicant',
  key: 'applicantId',
  name: '申请人',
  type: 'USER',
  required: true,
  writable: false,
  defaulted: false,
  referenceProperties: ['id', 'number', 'name'],
  target: 'USER',
  category: null,
  options: [],
  maxLength: null,
  precision: null,
  scale: null,
};
const detail: BillObjectDetail = {
  ...travel,
  fields: [
    applicant,
    {
      ...applicant,
      id: 'project',
      key: 'projectId',
      name: '项目',
      type: 'REFERENCE',
      target: 'BILL',
      objectRef: {
        objectKey: 'demo.office.project',
        version: 3,
        properties: [{ id: 'field:place', name: '目的地', type: 'TEXT' }],
      },
      referenceProperties: ['number', 'name', 'field:place'],
    },
    {
      ...applicant,
      id: 'days',
      key: 'days',
      name: '出差天数',
      type: 'DECIMAL',
      target: null,
      referenceProperties: [],
      precision: 6,
      scale: 2,
    },
  ],
  entries: [
    {
      id: 'fees',
      key: 'cost',
      name: '预计费用',
      fields: [
        {
          ...applicant,
          id: 'type',
          key: 'kind',
          name: '费用项目',
          type: 'ENUM',
          writable: true,
          referenceProperties: [],
          target: null,
          options: [{ value: 'taxi', label: '出租车', disabled: true }],
        },
      ],
    },
  ],
};
const privileges = ['current-user-permissions', billObjectAccess.prefix];
const travelDetailKey = billObjectKeys.detail(travel.objectKey, travel.version);
let host: HTMLDivElement;
let root: Root;
let client: QueryClient;
const getRow = (key: string) =>
  host.querySelector<HTMLTableRowElement>('tr[data-row-key="' + key + '"]');
const click = (element: HTMLElement) => act(async () => element.click());
const change = (input: HTMLInputElement, value: string) => {
  Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, value);
  input.dispatchEvent(new Event('input', { bubbles: true }));
};
const render = () =>
  act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          <BillObjectListPage
            active
            appNumber="development"
            title="业务对象目录"
            componentKey="sys/development/bill-object"
            tabKey="objects"
          />
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );

beforeEach(() => {
  installJsdomBrowserStubs();
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
  useUserStore.setState({
    userInfo: {
      id: '1',
      name: '管理员',
      administrator: true,
      username: 'admin',
      avatar: '',
      themeColor: '',
      assignments: [],
    },
  });
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  client.setQueryData(privileges, ['*']);
  client.setQueryData(billObjectKeys.lists(), [leave, travel]);
  vi.spyOn(billObjectApi, 'list').mockResolvedValue([leave, travel]);
  vi.spyOn(billObjectApi, 'detail').mockResolvedValue(detail);
});
afterEach(async () => {
  await act(async () => root.unmount());
  host.remove();
  client.clear();
  useUserStore.getState().clearUser();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

it('领域与应用共同区分重名应用，筛选目录不请求单据数据', async () => {
  const other = {
    ...travel,
    domain: 'test',
    domainName: '其他领域',
    objectKey: 'test.office.travel',
  };
  client.setQueryData(billObjectKeys.lists(), [leave, travel, other]);
  await render();
  expect(getRow(leave.objectKey)?.textContent).toContain('代码定义');
  expect(getRow(travel.objectKey)?.textContent).toContain('设计器');
  const treeItem = (name: string) =>
    [...host.querySelectorAll<HTMLElement>('.sm-list-tree-content span')].find(
      (node) => node.textContent === name && !node.children.length,
    )!;
  await click(treeItem(leave.domainName));
  await click(treeItem(leave.appName));
  expect(getRow(other.objectKey)).toBeNull();
  const search = host.querySelector<HTMLInputElement>('input[placeholder="搜索单据名称或对象键"]')!;
  await act(async () => change(search, 'TRAVEL'));
  await act(async () => {
    search.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', keyCode: 13, bubbles: true }),
    );
  });
  expect(getRow(travel.objectKey)?.textContent).toContain('查询、读取、创建草稿、准备草稿、引用');
  expect(getRow(leave.objectKey)).toBeNull();
  expect(billObjectApi.list).not.toHaveBeenCalled();
  expect(billObjectApi.detail).not.toHaveBeenCalled();
});

it('展开查看单头引用和分录枚举，搜索字段后撤销详情授权立即关闭', async () => {
  client.setQueryData(travelDetailKey, detail);
  await render();
  await click(getRow(travel.objectKey)!.querySelector('button')!);
  const dialog = document.querySelector<HTMLElement>('[role="dialog"]')!;
  expect(dialog.textContent).toContain('预计费用');
  expect(dialog.querySelector('tr[data-row-key="head:days"]')?.textContent).toContain('小数');
  expect(dialog.textContent).not.toContain('金额');
  expect(dialog.textContent).toContain('系统字段');
  const expand = (key: string) =>
    click(dialog.querySelector<HTMLButtonElement>('tr[data-row-key="' + key + '"] button')!);
  await expand('head:applicantId');
  expect(dialog.textContent).toContain('有默认值　否');
  expect(dialog.textContent).toContain('名称（name）');
  await expand('head:projectId');
  expect(dialog.textContent).toContain('业务对象 · demo.office.project V3');
  expect(dialog.textContent).toContain('目的地（field:place） · 文本');
  await expand('cost:kind');
  expect(dialog.textContent).toContain('出租车（taxi） · 已停用');
  await act(async () =>
    change(
      dialog.querySelector<HTMLInputElement>('input[placeholder="搜索字段名称或业务键"]')!,
      'kind',
    ),
  );
  expect(dialog.textContent).toContain('费用项目');
  expect(dialog.textContent).not.toContain('申请人');
  await act(async () => {
    client.setQueryData(privileges, [billObjectAccess.permissions.list]);
  });
  await vi.waitFor(() => expect(document.querySelector('[role="dialog"]')).toBeNull());
  expect(getRow(travel.objectKey)?.querySelector('button')).toBeNull();
});

it('普通用户即使缓存通配权限也不能查看目录或请求列表', async () => {
  useUserStore.getState().clearUser();
  await render();
  expect(host.textContent).toContain('无权访问业务对象目录');
  expect(host.textContent).not.toContain(leave.name);
  expect(billObjectApi.list).not.toHaveBeenCalled();
});

it('刷新列表发现新版本后，在打开的详情中重新获取最新结构', async () => {
  client.setQueryData(travelDetailKey, detail);
  await render();
  await click(getRow(travel.objectKey)!.querySelector('button')!);
  expect(document.body.textContent).toContain('预计费用');
  vi.mocked(billObjectApi.detail).mockClear();
  const version = travel.version + 1;
  vi.mocked(billObjectApi.detail).mockResolvedValue({ ...detail, version, entries: [] });
  await act(async () => {
    client.setQueryData(billObjectKeys.lists(), [{ ...travel, version }]);
  });
  const dialog = document.querySelector('[role="dialog"]')!;
  await vi.waitFor(() => expect(dialog.textContent).toContain('定义版本V' + version));
  expect(dialog.textContent).not.toContain('预计费用');
  expect(billObjectApi.detail).toHaveBeenCalledOnce();
});

it('从旧列表打开新版详情时只刷新一次列表，切换缓存键不重复请求详情', async () => {
  const version = travel.version + 1;
  const published = { ...travel, name: '新版出差申请', version };
  const snapshot = { ...detail, ...published, entries: [] };
  vi.mocked(billObjectApi.detail).mockResolvedValue(snapshot);
  vi.mocked(billObjectApi.list).mockResolvedValue([leave, published]);
  await render();
  await click(getRow(travel.objectKey)!.querySelector('button')!);
  await vi.waitFor(() => expect(getRow(travel.objectKey)?.textContent).toContain(published.name));
  const dialog = document.querySelector('[role="dialog"]')!;
  expect(dialog.textContent).toContain('V' + version);
  expect(dialog.textContent).not.toContain('预计费用');
  expect(client.getQueryData(billObjectKeys.detail(travel.objectKey, version))).toEqual(snapshot);
  expect(billObjectApi.list).toHaveBeenCalledOnce();
  expect(billObjectApi.detail).toHaveBeenCalledOnce();
});

it.each([
  [100403, '无权访问该对象'],
  [100404, '未找到已发布的单据定义'],
] as const)('刷新详情返回 %i 时不继续显示缓存的字段', async (apiCode, message) => {
  client.setQueryData(travelDetailKey, detail);
  await render();
  await click(getRow(travel.objectKey)!.querySelector('button')!);
  expect(document.body.textContent).toContain('预计费用');
  vi.mocked(billObjectApi.detail).mockRejectedValue(
    new ApiError({ source: 'API', apiCode, message }),
  );
  await act(async () => {
    await client.invalidateQueries({ queryKey: travelDetailKey });
  });
  await vi.waitFor(() => expect(document.body.textContent).toContain(message));
  expect(document.body.textContent).not.toContain('预计费用');
  expect(billObjectApi.detail).toHaveBeenCalledWith(travel.objectKey, expect.any(AbortSignal));
});
