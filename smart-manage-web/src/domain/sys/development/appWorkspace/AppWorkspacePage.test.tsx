// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { App, ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { OperationConfirmProvider } from '@/domain/common/component/OperationConfirmProvider';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { useUserStore } from '@/stores/user';
import { useWorkbenchStore } from '@/stores/workbench';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { appSolutionAccess } from '../appSolution/permissions';
import { billConversionAccess } from '../billConversion/permissions';
import { billDesignAccess } from '../billDesign/permissions';
import { billObjectAccess } from '../billObject/permissions';
import { appWorkspaceApi } from './api';
import AppWorkspacePage from './AppWorkspacePage';
import { groupTree } from './groups';
import { appWorkspaceAccess } from './permissions';
import type { WorkspaceGroup, WorkspaceRelation, WorkspaceResource } from './types';

const navigate = vi.hoisted(() => vi.fn());
vi.mock('@/pages/workbench/useMenuNavigation', () => ({ useMenuNavigation: () => () => navigate }));
vi.mock('@/domain/common/registry/domainExtensions', () => ({ getDomainMenu: () => undefined }));

const travel: WorkspaceResource = {
  kind: 'BILL',
  application: 'demo.office',
  resourceId: '33',
  groupId: '10',
  number: 'demo.office.travel',
  name: '出差申请',
  status: 'CHANGED',
  publishedVersion: '2',
};
const related: WorkspaceRelation = {
  kind: 'RULE',
  application: 'another.office',
  resourceId: '66',
  number: 'TRAVEL_EXPENSE',
  name: '生成差旅报销草稿',
  status: 'PUBLISHED',
  publishedVersion: '3',
  sourceKey: 'another.office.trip',
  sourceVersion: 4,
  targetKey: travel.number,
  targetVersion: 2,
  relation: '目标单据 · 版本 2',
};
const travelGroup: WorkspaceGroup = {
  id: '10',
  number: 'TRIP',
  name: '差旅',
  parentId: null,
  seq: 10,
  version: 3,
};
let host: HTMLDivElement;
let root: Root;
let client: QueryClient;

beforeEach(() => {
  installJsdomBrowserStubs();
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
  useUserStore.getState().setUserInfo({
    id: '1',
    username: 'admin',
    name: '管理员',
    administrator: true,
    currentOrgId: 'org',
    themeColor: '',
    assignments: [],
    avatar: '',
  });
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  for (const access of [
    appWorkspaceAccess,
    billDesignAccess,
    billObjectAccess,
    billConversionAccess,
    appSolutionAccess,
  ]) {
    client.setQueryData(['current-user-permissions', access.prefix], ['*']);
  }
  vi.spyOn(appWorkspaceApi, 'catalog').mockResolvedValue([
    { domain: 'demo', domainName: '演示', app: 'office', appName: '办公' },
    { domain: 'another', domainName: '其他', app: 'office', appName: '办公' },
  ]);
  vi.spyOn(appWorkspaceApi, 'groups').mockImplementation(async (application) =>
    application === travel.application ? [travelGroup] : [],
  );
  vi.spyOn(appWorkspaceApi, 'listPage').mockImplementation(async (params) => {
    const records = [travel, related].filter(
      (row) =>
        row.application === params.application &&
        row.kind === params.kind &&
        (!params.resourceId || params.resourceId === row.resourceId) &&
        (!params.groupId || row.groupId === params.groupId) &&
        (!params.ungrouped || !row.groupId),
    );
    return { pageNum: params.pageNum, pageSize: params.pageSize, total: records.length, records };
  });
  vi.spyOn(appWorkspaceApi, 'relations').mockResolvedValue([related]);
});

afterEach(async () => {
  await act(async () => root.unmount());
  host.remove();
  client.clear();
  navigate.mockClear();
  useUserStore.getState().clearUser();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

async function render(active = true) {
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider
          theme={{ zeroRuntime: true, token: { motion: false } }}
          button={{ autoInsertSpace: false }}
        >
          <App>
            <OperationConfirmProvider>
              <AppWorkspacePage
                active={active}
                appNumber="development"
                title="应用开发"
                componentKey="sys/development/app-workspace"
                tabKey="workspace"
              />
            </OperationConfirmProvider>
          </App>
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
}

async function waitFor(check: () => void) {
  // 查询通知和表格尺寸测量分多个任务更新，每一轮都在 act 中完成。
  const deadline = Date.now() + 3000;
  for (;;) {
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, 5));
    });
    try {
      check();
      return;
    } catch (error) {
      if (Date.now() >= deadline) throw error;
    }
  }
}
const row = (resource: WorkspaceResource) =>
  host.querySelector<HTMLTableRowElement>('tr[data-row-key="' + resource.resourceId + '"]');
const button = (text: string) =>
  [...document.querySelectorAll('button')].find((item) => item.textContent === text);
const group = (text: string) =>
  [...host.querySelectorAll<HTMLElement>('.sm-list-tree-content span')].find(
    (item) => !item.children.length && item.textContent === text,
  );
const click = (element: HTMLElement) => act(async () => element.click());

it('保留匹配组的完整上级路径，修改时排除自身与下级', () => {
  const child = { ...travelGroup, id: '11', number: 'TRAVEL', name: '申请', parentId: '10' };
  expect(groupTree([child, travelGroup], 'tra')).toMatchObject([
    { title: '差旅', children: [{ title: '申请' }] },
  ]);
  expect(groupTree([travelGroup, child], '', '10')).toEqual([]);
});

it('编码和名称分列，分组筛选预填新建上下文，打开表单时保留原对象', async () => {
  await render();
  await waitFor(() => expect(row(travel)).not.toBeNull());
  expect(host.textContent).not.toContain('审批流程');
  const cells = [...row(travel)!.cells].map((cell) => cell.textContent);
  expect(cells).toEqual(expect.arrayContaining([travel.number, travel.name, '有未发布修改']));
  await click(group('未分组')!);
  await waitFor(() => expect(row(travel)).toBeNull());
  expect(appWorkspaceApi.listPage).toHaveBeenLastCalledWith(
    expect.objectContaining({ ungrouped: true }),
  );
  await click(group('差旅')!);
  await waitFor(() => expect(row(travel)).not.toBeNull());
  await click(button('新增单据')!);
  expect(navigate).toHaveBeenCalledWith({
    intent: 'new',
    application: travel.application,
    workspaceGroupId: travel.groupId,
    workspaceGroupName: travelGroup.name,
  });
  await click(button('新增基础资料')!);
  expect(navigate).toHaveBeenLastCalledWith({
    intent: 'new',
    application: travel.application,
    objectKind: 'MASTER_DATA',
    workspaceGroupId: travel.groupId,
    workspaceGroupName: travelGroup.name,
  });
  await click(row(travel)!);
  await click(button('表单布局')!);
  expect(navigate).toHaveBeenCalledWith({ objectKey: travel.number, view: 'form' });
  await render(false);
  vi.mocked(appWorkspaceApi.listPage).mockClear();
  await render();
  await waitFor(() =>
    expect(appWorkspaceApi.listPage).toHaveBeenCalledWith(
      expect.objectContaining({ groupId: '10' }),
    ),
  );
  expect(button('表单布局')).toBeDefined();
});

it('选择基础资料按对象类型重查，名称与编码分列并隐藏创建转换规则入口', async () => {
  const city: WorkspaceResource = {
    ...travel,
    objectKind: 'MASTER_DATA',
    name: '差旅城市',
    number: 'demo.office.city',
    resourceId: '93',
  };
  vi.mocked(appWorkspaceApi.listPage).mockImplementation(async (params) => ({
    pageNum: params.pageNum,
    pageSize: params.pageSize,
    total: 1,
    records: params.objectKind === 'MASTER_DATA' ? [city] : [travel],
  }));
  await render();
  await waitFor(() => expect(row(travel)).not.toBeNull());
  await click(row(travel)!);
  expect(button('新建转换规则')).toBeDefined();
  await act(async () => {
    host
      .querySelector('[aria-label="筛选对象类型"]')!
      .dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
  });
  await click(document.querySelector<HTMLElement>('[title="基础资料"]')!);
  await waitFor(() => expect(row(city)).not.toBeNull());
  await click(row(city)!);
  expect([...row(city)!.cells].map((cell) => cell.textContent)).toEqual(
    expect.arrayContaining([city.number, city.name, '基础资料']),
  );
  expect(button('新建转换规则')).toBeUndefined();
});

it('从搜索结果定位跨应用关联，返回原应用、分组、关键字和选中记录', async () => {
  await render();
  await waitFor(() => expect(group('差旅')).toBeDefined());
  await click(group('差旅')!);
  await searchTravel();
  await click(button('关联')!);
  await waitFor(() => expect(button(related.number)).toBeDefined());
  expect(appWorkspaceApi.relations).toHaveBeenCalledWith(
    {
      application: travel.application,
      kind: travel.kind,
      resourceId: travel.resourceId,
    },
    expect.any(AbortSignal),
  );
  await click(button(related.number)!);
  await waitFor(() => expect(row(related)).not.toBeNull());
  expect(row(related)?.textContent).toContain('another.office.trip · V4');
  expect(row(related)?.textContent).toContain(travel.number + ' · V2');
  expect(appWorkspaceApi.listPage).toHaveBeenLastCalledWith(
    expect.objectContaining({
      application: related.application,
      kind: 'RULE',
      resourceId: related.resourceId,
    }),
    expect.any(AbortSignal),
  );
  await click(button('返回原列表')!);
  await waitFor(() => expect(button('表单布局')).toBeDefined());
  expect(host.textContent).toContain('关键词：出差');
  expect(resourceSearch().value).toBe('出差');
  expect(appWorkspaceApi.listPage).toHaveBeenLastCalledWith(
    expect.objectContaining({
      application: travel.application,
      groupId: '10',
      keyword: '出差',
      kind: 'BILL',
    }),
  );
});

it('工作台撤权时立即隐藏缓存资源', async () => {
  await render();
  await waitFor(() => expect(row(travel)).not.toBeNull());
  await act(async () => {
    client.setQueryData(['current-user-permissions', appWorkspaceAccess.prefix], []);
  });
  await waitFor(() => expect(host.textContent).toContain('无权访问应用开发'));
  expect(host.textContent).not.toContain(travel.name);
  expect(appWorkspaceApi.catalog).toHaveBeenCalledTimes(1);
});

it('打开新增分组自动带入上级，保存后定位子分组', async () => {
  const child = {
    ...travelGroup,
    id: '11',
    number: 'COST',
    name: '费用',
    parentId: '10',
    version: 1,
  };
  vi.spyOn(appWorkspaceApi, 'saveGroup').mockImplementation(async () => {
    vi.mocked(appWorkspaceApi.groups).mockResolvedValue([travelGroup, child]);
    return child;
  });
  await render();
  await waitFor(() => expect(group('差旅')).toBeDefined());
  await click(group('差旅')!);
  await click(host.querySelector<HTMLButtonElement>('button[aria-label="新增分组"]')!);
  const dialog = document.querySelector<HTMLElement>('[role="dialog"]')!;
  expect(dialog.textContent).toContain('差旅');
  await act(async () => {
    for (const field of ['number', 'name'] as const) {
      const input = dialog.querySelector<HTMLInputElement>('#' + field)!;
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
        input,
        child[field],
      );
      input.dispatchEvent(new Event('input', { bubbles: true }));
    }
  });
  await click(button('保存')!);
  await waitFor(() => expect(group('费用')).toBeDefined());
  expect(appWorkspaceApi.saveGroup).toHaveBeenCalledWith(
    expect.objectContaining({
      application: travel.application,
      number: 'COST',
      name: '费用',
      parentId: '10',
      seq: 10,
    }),
  );
  expect(appWorkspaceApi.listPage).toHaveBeenLastCalledWith(
    expect.objectContaining({ groupId: '11' }),
  );
});

it('重新激活时原行已被移组，按本地标识核对后提供定位', async () => {
  await render();
  await waitFor(() => expect(row(travel)).not.toBeNull());
  await click(group('差旅')!);
  await waitFor(() => expect(row(travel)).not.toBeNull());
  await click(row(travel)!);
  await render(false);
  vi.mocked(appWorkspaceApi.listPage).mockImplementation(async (params) => {
    const records = params.groupId ? [] : [{ ...travel, groupId: undefined }];
    return { pageNum: 1, pageSize: 20, total: records.length, records };
  });
  await render(true);
  await waitFor(() => expect(button('定位')).toBeDefined());
  expect(host.textContent).toContain('所在分组为未分组');
  await click(button('定位')!);
  await waitFor(() => expect(row(travel)).not.toBeNull());
  expect(button('返回原列表')).toBeDefined();
});

it('未授权身份不能读取应用目录', async () => {
  client.setQueryData(['current-user-permissions', appWorkspaceAccess.prefix], []);
  await render();
  expect(host.textContent).toContain('无权访问应用开发');
  expect(appWorkspaceApi.catalog).not.toHaveBeenCalled();
  expect(appWorkspaceApi.listPage).not.toHaveBeenCalled();
});

it('有新增权限但不能移动资源时，新建和源单预填均不绑定所选分组', async () => {
  const permissions = appWorkspaceAccess.permissions;
  client.setQueryData(
    ['current-user-permissions', appWorkspaceAccess.prefix],
    [permissions.list, permissions.catalog, permissions.groups],
  );
  const add = vi.spyOn(useWorkbenchStore.getState(), 'openAddNewTab').mockReturnValue('opened');
  await render();
  await waitFor(() => expect(group('差旅')).toBeDefined());
  await click(group('差旅')!);
  await waitFor(() => expect(row(travel)).not.toBeNull());
  expect(button('移动分组')).toBeUndefined();
  await click(button('新增单据')!);
  expect(navigate).toHaveBeenCalledWith({ intent: 'new', application: travel.application });
  await click(row(travel)!);
  await click(button('新建转换规则')!);
  expect(add).toHaveBeenCalledWith('development', componentKeys.billConversionEdit, {
    application: travel.application,
    sourceKey: travel.number,
  });
});

it('并发删除的分组首次查询失败后，重试刷新目录仍可切回全部资源', async () => {
  await render();
  await waitFor(() => expect(row(travel)).not.toBeNull());
  vi.mocked(appWorkspaceApi.groups).mockResolvedValue([]);
  const listPage = vi.mocked(appWorkspaceApi.listPage);
  const original = listPage.getMockImplementation()!;
  listPage.mockImplementation((params, signal) => {
    if (params.groupId === travelGroup.id) return Promise.reject(new Error('分组已移除'));
    return original(params, signal);
  });
  await click(group('差旅')!);
  await waitFor(() => expect(button('重试')).toBeDefined());
  await click(button('重试')!);
  await waitFor(() => expect(button('查看全部')).toBeDefined());
  expect(button('重试')).toBeUndefined();
  await click(button('查看全部')!);
  await waitFor(() => expect(row(travel)).not.toBeNull());
});

it('切到没有对象的同名应用后禁止旧响应覆盖列表，新建仍带上空应用', async () => {
  let release!: (rows: WorkspaceResource[]) => void;
  const pending = new Promise<WorkspaceResource[]>((resolve) => {
    release = resolve;
  });
  vi.mocked(appWorkspaceApi.listPage).mockImplementationOnce(async () => ({
    pageNum: 1,
    pageSize: 20,
    total: 1,
    records: await pending,
  }));
  await render();
  await waitFor(() => expect(appWorkspaceApi.listPage).toHaveBeenCalledTimes(1));
  await switchApplication('其他 / 办公');
  await waitFor(() => expect(button('新增单据')?.disabled).toBe(false));
  expect(appWorkspaceApi.listPage).toHaveBeenLastCalledWith(
    expect.objectContaining({ application: 'another.office', kind: 'BILL' }),
  );
  await act(async () => release([travel]));
  await click(button('新增单据')!);
  expect(row(travel)).toBeNull();
  expect(navigate).toHaveBeenCalledWith({ intent: 'new', application: 'another.office' });
});

it('移到未分组使用原归属做并发核对，成功后选中移动的记录', async () => {
  const move = vi.spyOn(appWorkspaceApi, 'move').mockImplementation(async () => {
    vi.mocked(appWorkspaceApi.listPage).mockResolvedValue({
      pageNum: 1,
      pageSize: 20,
      total: 1,
      records: [{ ...travel, groupId: undefined }],
    });
  });
  await render();
  await waitFor(() => expect(row(travel)).not.toBeNull());
  await click(row(travel)!);
  await click(button('移动分组')!);
  await act(async () => {
    document
      .querySelector('[role="dialog"] #parentId')!
      .dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
  });
  await click([...document.querySelectorAll<HTMLElement>('[title="未分组"]')].at(-1)!);
  await click(button('确定')!);
  await waitFor(() => expect(move).toHaveBeenCalled());
  expect(move.mock.calls[0]![0]).toEqual({
    application: travel.application,
    kind: 'BILL',
    resourceId: travel.resourceId,
    expectedGroupId: '10',
    groupId: null,
  });
  await waitFor(() => expect(row(travel)?.textContent).toContain('未分组'));
  expect(button('表单布局')).toBeDefined();
});

it('只有设计列表权限时，当前单据仍可查看摘要、不可打开设计或查询关联', async () => {
  client.setQueryData(
    ['current-user-permissions', billDesignAccess.prefix],
    [billDesignAccess.permissions.list],
  );
  client.setQueryData(['current-user-permissions', billObjectAccess.prefix], []);
  await render();
  await waitFor(() => expect(row(travel)).not.toBeNull());
  await click(row(travel)!);
  expect(button(travel.number)).toBeUndefined();
  expect(button('新增单据')).toBeUndefined();
  expect(button('新增基础资料')).toBeUndefined();
  expect(button('表单布局')).toBeUndefined();
  expect(button('关联')?.disabled).toBe(true);
  expect(appWorkspaceApi.relations).not.toHaveBeenCalled();
});

const resourceSearch = () =>
  host.querySelector<HTMLInputElement>('input[placeholder="搜索编码或名称"]')!;
const groupSearch = () =>
  host.querySelector<HTMLInputElement>('input[placeholder="搜索分组编码或名称"]')!;

async function typeSearch(search: HTMLInputElement, text: string) {
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(search, text);
    search.dispatchEvent(new Event('input', { bubbles: true }));
  });
}

async function searchTravel() {
  const search = resourceSearch();
  await typeSearch(search, '出差');
  await act(async () => {
    search.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', keyCode: 13, bubbles: true }),
    );
  });
  await waitFor(() => expect(row(travel)).not.toBeNull());
  await click(row(travel)!);
}

async function switchApplication(name: string) {
  await act(async () => {
    host
      .querySelector('[aria-label="切换应用"]')!
      .dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
  });
  await click(document.querySelector<HTMLElement>(`[title="${name}"]`)!);
}

it('切换到空应用再返回可恢复原分组、搜索和选中记录', async () => {
  await render();
  await waitFor(() => expect(group('差旅')).toBeDefined());
  await typeSearch(groupSearch(), '差旅');
  await click(group('差旅')!);
  await searchTravel();
  await switchApplication('其他 / 办公');
  await waitFor(() => expect(row(travel)).toBeNull());
  expect(resourceSearch().value).toBe('');
  expect(groupSearch().value).toBe('');
  expect(appWorkspaceApi.listPage).toHaveBeenLastCalledWith(
    expect.objectContaining({ application: 'another.office', keyword: undefined }),
  );
  await switchApplication('演示 / 办公');
  await waitFor(() => expect(button('表单布局')).toBeDefined());
  expect(resourceSearch().value).toBe('出差');
  expect(groupSearch().value).toBe('差旅');
  expect(appWorkspaceApi.listPage).toHaveBeenLastCalledWith(
    expect.objectContaining({ application: travel.application, groupId: '10', keyword: '出差' }),
  );
  await click(host.querySelector<HTMLElement>('.sm-list-filter-summary-tag [role="button"]')!);
  await waitFor(() => expect(host.textContent).not.toContain('关键词：出差'));
  expect(resourceSearch().value).toBe('');
});

it('删除选中的空分组后直接返回上级，不向后端重查已失效的分组', async () => {
  const empty = { ...travelGroup, id: '14', number: 'EMPTY', name: '空组' };
  vi.mocked(appWorkspaceApi.groups).mockResolvedValue([empty]);
  const remove = vi.spyOn(appWorkspaceApi, 'deleteGroup').mockImplementation(async () => {
    vi.mocked(appWorkspaceApi.groups).mockResolvedValue([]);
    vi.mocked(appWorkspaceApi.listPage).mockClear();
  });
  await render();
  await waitFor(() => expect(group('空组')).toBeDefined());
  await click(group('空组')!);
  await waitFor(() =>
    expect(appWorkspaceApi.listPage).toHaveBeenLastCalledWith(
      expect.objectContaining({ groupId: '14' }),
    ),
  );
  await click(host.querySelector<HTMLButtonElement>('button[aria-label="删除分组"]')!);
  await waitFor(() => expect(button('确定')).toBeDefined());
  await click(button('确定')!);
  await waitFor(() => expect(remove).toHaveBeenCalledOnce());
  await waitFor(() => expect(row(travel)).not.toBeNull());
  expect(appWorkspaceApi.listPage).not.toHaveBeenCalledWith(
    expect.objectContaining({ groupId: '14' }),
  );
});
