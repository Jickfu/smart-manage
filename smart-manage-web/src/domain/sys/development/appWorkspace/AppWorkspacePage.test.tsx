// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { App, ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import * as userApi from '@/api/user';
import { OperationConfirmProvider } from '@/domain/common/component/OperationConfirmProvider';
import { PageTabTitleContext } from '@/domain/common/page/tab/pageTabTitleContext';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { useUserStore } from '@/stores/user';
import { useWorkbenchStore } from '@/stores/workbench';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { appApi } from '../../base/app/api';
import { appAccess } from '../../base/app/permissions';
import { appQueryKeys } from '../../base/app/queryKeys';
import * as selector from '@/domain/common/component/RefSelector';
import { authorizationQuery } from '../../base/role/authorizationQuery';
import { orgApi } from '../../base/org/api';
import { userAccess } from '../../base/user/permissions';
import { roleAccess } from '../../base/role/permissions';
import { numberRuleAccess } from '../../base/numberRule/permissions';
import { fileConfigAccess } from '../../base/fileConfig/permissions';
import { menuAccess } from '../../base/menu/permissions';
import { appSolutionAccess } from '../appSolution/permissions';
import { billConversionAccess } from '../billConversion/permissions';
import { billDesignAccess } from '../billDesign/permissions';
import { billDesignApi } from '../billDesign/api';
import { billObjectAccess } from '../billObject/permissions';
import { appWorkspaceApi } from './api';
import { releaseApi } from './release/api';
import { OperationType } from '@/domain/common/page/types';
import AppWorkspacePage from './AppWorkspacePage';
import { groupTree } from './groups';
import type { MenuCompilation } from './menuCompilation';
import { appWorkspaceAccess } from './permissions';
import type { WorkspaceGroup, WorkspaceRelation, WorkspaceResource } from './types';

const navigate = vi.hoisted(() => vi.fn());
const tabTitle = vi.fn();
vi.mock('@/services/useMenuNavigation', () => ({ useMenuNavigation: () => () => navigate }));
vi.mock('@/domain/common/registry/domainExtensions', () => ({
  getDomainMenu: () => undefined,
  getBillFormHandler: () => undefined,
}));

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
    appAccess,
    menuAccess,
    billDesignAccess,
    billObjectAccess,
    billConversionAccess,
    appSolutionAccess,
    userAccess,
    roleAccess,
    numberRuleAccess,
    fileConfigAccess,
  ]) {
    client.setQueryData(['current-user-permissions', access.prefix], ['*']);
  }
  const appStatus = { managed: false, enabled: true, launched: false, version: 0 };
  vi.spyOn(appWorkspaceApi, 'catalog').mockResolvedValue([
    {
      ...appStatus,
      id: '1',
      domainId: '11',
      domain: 'demo',
      domainName: '演示',
      app: 'office',
      appName: '办公',
    },
    {
      ...appStatus,
      id: '2',
      domainId: '12',
      domain: 'another',
      domainName: '其他',
      app: 'office',
      appName: '办公',
    },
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
  tabTitle.mockClear();
  useUserStore.getState().clearUser();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

async function render(active = true, context?: Record<string, string>) {
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider
          theme={{ zeroRuntime: true, token: { motion: false } }}
          button={{ autoInsertSpace: false }}
        >
          <App>
            <OperationConfirmProvider>
              <PageTabTitleContext.Provider value={{ pageType: 'LIST', setTabTitle: tabTitle }}>
                <AppWorkspacePage
                  active={active}
                  context={context}
                  appNumber="development"
                  title="应用开发"
                  componentKey="sys/development/app-workspace"
                  tabKey="workspace"
                />
              </PageTabTitleContext.Provider>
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
const segment = (text: string) =>
  [...document.querySelectorAll<HTMLElement>('.ant-segmented-item-label')].find(
    (element) => element.textContent === text,
  );

it('复制与本地发布共用计划页面，按来源应用重开已完成计划时只读', async () => {
  const add = vi.spyOn(useWorkbenchStore.getState(), 'openAddNewTab').mockReturnValue('opened');
  const open = vi.spyOn(useWorkbenchStore.getState(), 'openBillTab').mockReturnValue('opened');
  const list = vi.spyOn(releaseApi, 'list').mockResolvedValue([
    {
      id: '9007199254740999',
      version: 3,
      application: travel.application,
      mode: 'COPY',
      target: 'demo.travel',
      name: '差旅服务',
      status: 'SUCCESS',
      count: 3,
      updateTime: '2026-01-02 10:00:00',
    },
  ]);
  await render();
  await waitFor(() => expect(button('复制应用')).toBeDefined());
  await click(button('复制应用')!);
  expect(add).toHaveBeenCalledWith('development', componentKeys.appReleasePlan, {
    application: travel.application,
    mode: 'COPY',
    appName: '办公',
  });
  expect(list).not.toHaveBeenCalled();
  await click(segment('发布计划')!);
  await waitFor(() => expect(button('demo.travel')).toBeDefined());
  expect(list.mock.calls[0]?.[0]).toBe(travel.application);
  expect(host.textContent).toContain('差旅服务');
  await click(button('协同发布')!);
  expect(add).toHaveBeenLastCalledWith('development', componentKeys.appReleasePlan, {
    application: travel.application,
    mode: 'PUBLISH',
    appName: '办公',
  });
  await click(button('demo.travel')!);
  expect(open).toHaveBeenCalledWith(
    'development',
    componentKeys.appReleasePlan,
    '9007199254740999',
    OperationType.VIEW,
  );
});

it('从已发布设计单据新增报表，首次保存带入分组和来源版本，发布沿用服务端返回的版本', async () => {
  const definition = {
    name: '申请统计',
    reportKey: 'demo.office.trip_count',
    objectKey: travel.number,
    sourceVersion: 2,
    grouping: 'STATUS' as const,
    period: 'MONTH' as const,
    statuses: [],
  };
  const saved = { id: '891', version: 5, changed: true, publishedVersion: 0, definition };
  vi.spyOn(appWorkspaceApi, 'reportCatalog').mockResolvedValue({
    sources: [
      { objectKey: travel.number, name: travel.name, version: 2, workflow: false, fields: [] },
    ],
    reports: [],
  });
  const save = vi.spyOn(appWorkspaceApi, 'saveReport').mockResolvedValue(saved);
  const publish = vi
    .spyOn(appWorkspaceApi, 'publishReport')
    .mockResolvedValue({ ...saved, version: 6, publishedVersion: 1, changed: false });
  await render();
  await waitFor(() => expect(row(travel)).not.toBeNull());
  await click(row(travel)!);
  await click(button('新建报表')!);
  const input = (name: string) =>
    document.querySelector<HTMLInputElement>('input[aria-label="' + name + '"]');
  await waitFor(() => expect(input('报表编码')).not.toBeNull());
  expect(document.body.textContent).toContain('图表预览（示例数据）');
  await typeSearch(input('报表编码')!, 'trip_count');
  await typeSearch(input('报表名称')!, '申请统计');
  expect(button('发布')!.disabled).toBe(true);
  await click(button('保存草稿')!);
  await waitFor(() => expect(save).toHaveBeenCalledWith({ definition, workspaceGroupId: '10' }));
  await waitFor(() => expect(button('发布')?.disabled).toBe(false));
  expect(input('报表编码')?.disabled).toBe(true);
  await click(button('发布')!);
  await click(button('确认发布')!);
  await waitFor(() => expect(publish).toHaveBeenCalledWith(travel.application, '891', 5));
  await waitFor(() => expect(document.body.textContent).toContain('已发布 V1'));
  expect(button('发布')!.disabled).toBe(true);
}, 15000);

it('首页编排支持按卡片调序，保存当前应用和版本，发布前确认清空', async () => {
  const first = {
    reportKey: 'demo.office.trip_count',
    title: '申请数量',
    span: 2 as const,
    kind: 'COUNT' as const,
  };
  const second = { ...first, title: '状态分布', kind: 'CHART' as const };
  const current = {
    version: 5,
    changed: false,
    publishedVersion: 2,
    definition: { cards: [first, second] },
  };
  vi.spyOn(appWorkspaceApi, 'reportCatalog').mockResolvedValue({
    sources: [],
    reports: [{ reportKey: first.reportKey, name: '申请统计', version: 1, hasValue: false }],
  });
  vi.spyOn(appWorkspaceApi, 'homeLayout').mockResolvedValue(current);
  const save = vi
    .spyOn(appWorkspaceApi, 'saveHomeLayout')
    .mockImplementation(async (_application, version, definition) => ({
      ...current,
      version: version + 1,
      definition,
      changed: true,
    }));
  const publish = vi
    .spyOn(appWorkspaceApi, 'publishHomeLayout')
    .mockResolvedValue({ ...current, definition: { cards: [] }, version: 8, publishedVersion: 3 });
  await render();
  await waitFor(() => expect(button('首页编排')).toBeDefined());
  await click(button('首页编排')!);
  await waitFor(() => expect(button('下移')).toBeDefined());
  await click(button('下移')!);
  await click(button('保存草稿')!);
  await waitFor(() =>
    expect(save).toHaveBeenCalledWith(travel.application, 5, { cards: [second, first] }),
  );
  await waitFor(() => expect(button('发布')?.disabled).toBe(false));
  await click(button('移除')!);
  await click(button('移除')!);
  await click(button('保存草稿')!);
  await waitFor(() => expect(save).toHaveBeenCalledWith(travel.application, 6, { cards: [] }));
  await waitFor(() => expect(button('发布')?.disabled).toBe(false));
  await click(button('发布')!);
  expect(document.body.textContent).toContain('保留快速发起');
  await click(button('确认发布')!);
  await waitFor(() => expect(publish).toHaveBeenCalledWith(travel.application, 7));
}, 15000);

const navigation: MenuCompilation = {
  baseline: '1/18.0',
  stale: false,
  live: [
    {
      menu: {
        id: '18',
        version: 0,
        appId: '1',
        name: '报销菜单',
        number: 'expense',
        level: 1,
        permissionId: '31',
      },
      enabled: true,
    },
  ],
  draft: [],
  features: [],
  permissions: [{ id: '31', number: 'office:expense:open', name: '报销入口' }],
  installedMenuIds: [],
  quickLaunchCounts: { '18': 3 },
};

async function selectReadiness(label: string, value: string) {
  await act(async () => {
    host
      .querySelector('[aria-label="' + label + '"]')!
      .dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
  });
  await click(document.querySelector<HTMLElement>('.ant-select-item[title="' + value + '"]')!);
}

it('投用检查按具体命令核对服务，复检保留问题定位，切换报表导出不沿用命令', async () => {
  vi.spyOn(orgApi, 'tree').mockResolvedValue([]);
  const report = { key: 'demo.office.expense_total', name: '差旅进度', designId: '54' };
  const readiness = vi.spyOn(appWorkspaceApi, 'readiness').mockImplementation(async (request) => ({
    forecast: false,
    checkedAt: '2030-01-01 12:00:00',
    objects: [{ key: travel.number, name: travel.name, designId: travel.resourceId }],
    reports: [report],
    tasks: [
      { scenario: 'COMMAND', key: 'verify', source: travel.number, name: '复核申请', version: 2 },
    ],
    items:
      request.scenario === 'COMMAND'
        ? [
            {
              name: travel.name,
              code: travel.number,
              status: 'REVIEW',
              check: '操作服务',
              path: '命令 / verify / total',
              version: 2,
              binding: 'command:verify',
              location: 'DESIGN',
              reason: '记录状态需实际核对',
            },
          ]
        : [],
  }));
  await render();
  await waitFor(() => expect(segment('投用检查')).toBeDefined());
  await click(segment('投用检查')!);
  await waitFor(() => expect(host.textContent).toContain('只读检查 2030-01-01'));
  await selectReadiness('检查场景', '自定义操作');
  await selectReadiness('检查对象', travel.name);
  expect(button('检查')!.hasAttribute('disabled')).toBe(true);
  await selectReadiness('检查命令', '复核申请');
  await click(button('检查')!);
  await waitFor(() => expect(host.textContent).toContain('命令 / verify / total'));
  expect(readiness).toHaveBeenLastCalledWith(
    expect.objectContaining({
      objectKey: travel.number,
      scenario: 'COMMAND',
      taskKey: 'verify',
    }),
    expect.anything(),
  );
  await click(button('对象设计')!);
  await waitFor(() =>
    expect(navigate).toHaveBeenCalledWith({
      objectKey: travel.number,
      bindingId: 'command:verify',
    }),
  );
  await click(button('复检')!);
  await waitFor(() => expect(readiness).toHaveBeenCalledTimes(3));
  expect(host.querySelector('input[type=radio]:checked')).toBeTruthy();
  await selectReadiness('检查场景', '报表导出');
  await selectReadiness('检查报表', report.name);
  await click(button('检查')!);
  await waitFor(() => expect(readiness).toHaveBeenCalledTimes(4));
  expect(readiness.mock.calls.at(-1)?.[0]).toMatchObject({
    scenario: 'REPORT_EXPORT',
    objectKey: report.key,
  });
  expect(readiness.mock.calls.at(-1)?.[0].taskKey).toBeUndefined();
});

it('投用检查发现当前前端缺少表单插件，切换场景即取消旧结论的设计定位', async () => {
  vi.spyOn(orgApi, 'tree').mockResolvedValue([]);
  vi.spyOn(appWorkspaceApi, 'readiness').mockResolvedValue({
    forecast: false,
    objects: [{ key: travel.number, name: travel.name, designId: travel.resourceId }],
    reports: [],
    clients: [
      { source: travel.number, key: 'demo.missing', id: 'init', event: 'form.init', version: 2 },
    ],
    items: [],
  });
  await render();
  await waitFor(() => expect(segment('投用检查')).toBeDefined());
  await click(segment('投用检查')!);
  await waitFor(() => expect(host.textContent).toContain('demo.missing 未部署'));
  expect(host.textContent).toContain('阻断 1 项');
  // 尚未点“检查”时，上个场景发出的定位也应失效。
  let release!: (rows: WorkspaceResource[]) => void;
  const pending = new Promise<WorkspaceResource[]>((resolve) => {
    release = resolve;
  });
  const list = vi.mocked(appWorkspaceApi.listPage);
  list.mockClear();
  list.mockImplementationOnce(async () => ({
    pageNum: 1,
    pageSize: 100,
    total: 1,
    records: await pending,
  }));
  navigate.mockClear();
  await click(button('对象设计')!);
  await waitFor(() => expect(list).toHaveBeenCalledTimes(1));
  await selectReadiness('检查场景', '报表导出');
  expect(list.mock.calls[0]?.[1]?.aborted).toBe(true);
  await act(async () => release([travel]));
  expect(navigate).not.toHaveBeenCalled();
});

it('投用检查从已发布报表选择钻取对象，切换首页后保留筛选并按当前条件复检', async () => {
  vi.spyOn(orgApi, 'tree').mockResolvedValue([]);
  const published = { key: 'demo.office.expense_total', name: '报销统计', designId: '87' };
  const readiness = vi.spyOn(appWorkspaceApi, 'readiness').mockImplementation(async (request) => ({
    forecast: false,
    objects: [],
    reports: [published],
    items:
      request.scenario === 'HOME'
        ? [
            {
              status: 'BLOCK' as const,
              check: '首页卡片',
              name: '报销金额',
              code: published.key,
              reason: '依赖报表不可用',
              location: 'HOME' as const,
            },
          ]
        : [],
  }));
  await render();
  await waitFor(() => expect(segment('投用检查')).toBeDefined());
  await click(segment('投用检查')!);
  await waitFor(() => expect(host.textContent).toContain('检查结果'));
  await selectReadiness('检查场景', '明细钻取');
  expect(button('检查')!.hasAttribute('disabled')).toBe(true);
  await selectReadiness('检查报表', published.name);
  await click(button('检查')!);
  await waitFor(() => expect(button('复检')).toBeDefined());
  expect(readiness).toHaveBeenLastCalledWith(
    expect.objectContaining({ scenario: 'DRILL', objectKey: published.key }),
    expect.anything(),
  );
  await selectReadiness('检查场景', '首页卡片');
  await click(button('检查')!);
  await waitFor(() => expect(host.textContent).toContain('依赖报表不可用'));
  expect(host.textContent).toContain('专属首页');
  expect(button('首页编排')).toBeDefined();
  await click(button('复检')!);
  await waitFor(() => expect(readiness).toHaveBeenCalledTimes(4));
  expect(readiness).toHaveBeenLastCalledWith(
    expect.objectContaining({ scenario: 'HOME', objectKey: published.key }),
    expect.anything(),
  );
});

it('方案结果定位同名应用时按领域与编码消费一次，普通激活不打断当前浏览', async () => {
  const readiness = vi.spyOn(appWorkspaceApi, 'readiness').mockResolvedValue({
    forecast: true,
    reports: [],
    objects: [],
    items: [],
  });
  const context = { intent: 'readiness', application: related.application, revision: 'first' };
  await render();
  await waitFor(() => expect(segment('投用检查')).toBeDefined());
  await click(button('安装方案')!);
  expect(navigate).toHaveBeenLastCalledWith({
    intent: 'install',
    fromApplication: travel.application,
  });
  await render(true, context);
  await waitFor(() =>
    expect(readiness).toHaveBeenLastCalledWith(
      { application: related.application, scenario: 'CONFIG' },
      expect.anything(),
    ),
  );
  await click(segment('资源')!);
  const count = readiness.mock.calls.length;
  await render(false, context);
  await render(true, context);
  await waitFor(() => expect(segment('业务对象')).toBeDefined());
  expect(readiness).toHaveBeenCalledTimes(count);
  await render(true, { ...context, application: travel.application, revision: 'second' });
  await waitFor(() =>
    expect(readiness).toHaveBeenLastCalledWith(
      { application: travel.application, scenario: 'CONFIG' },
      expect.anything(),
    ),
  );
});

it('投用目标不存在时不以当前应用代替检查', async () => {
  const readiness = vi.spyOn(appWorkspaceApi, 'readiness');
  await render(true, { intent: 'readiness', application: 'demo.missing', revision: 'missing' });
  await waitFor(() => expect(document.body.textContent).toContain('目标应用或投用检查已不可用'));
  expect(readiness).not.toHaveBeenCalled();
});

it('投用检查使用当前应用、名称与编码分列，按检查项定位单据并支持复查', async () => {
  const readiness = vi.spyOn(appWorkspaceApi, 'readiness').mockResolvedValue({
    forecast: true,
    reports: [],
    objects: [{ key: travel.number, name: travel.name, designId: travel.resourceId }],
    items: [
      {
        status: 'BLOCK',
        check: '发布登记',
        name: travel.name,
        code: travel.number,
        reason: '尚无可用的发布版本',
        location: 'DESIGN',
      },
      {
        status: 'PASS',
        check: '菜单入口',
        name: travel.name,
        code: travel.number,
        reason: '正式菜单已启用',
        location: 'MENU',
      },
    ],
  });
  await render();
  await waitFor(() => expect(segment('投用检查')).toBeDefined());
  await click(segment('投用检查')!);
  await waitFor(() => expect(host.textContent).toContain('尚无可用的发布版本'));
  expect(readiness).toHaveBeenCalledWith(
    { application: 'demo.office', scenario: 'CONFIG' },
    expect.anything(),
  );
  expect(host.textContent).toContain('上线预测');
  expect(host.textContent).toContain('共 2 条');
  expect(host.textContent).toContain('阻断 1 项');
  expect([...host.querySelectorAll('th')].map((cell) => cell.textContent)).toEqual(
    expect.arrayContaining(['名称', '编码', '判断依据']),
  );
  await click(button('对象设计')!);
  expect(navigate).toHaveBeenCalledWith({ objectKey: travel.number });
  await click(button('复检')!);
  await waitFor(() => expect(readiness).toHaveBeenCalledTimes(2));
  await click(host.querySelector<HTMLInputElement>('.sm-list-toolbar input[type="checkbox"]')!);
  expect(host.textContent).not.toContain('正式菜单已启用');
  expect(host.textContent).toContain('共 1 条');
  await click(segment('资源')!);
  await click(segment('投用检查')!);
  await waitFor(() => expect(host.textContent).toContain('尚无可用的发布版本'));
  expect(host.textContent).not.toContain('正式菜单已启用');
});

it('初始化清单按组织和依赖展示资料，应用未上线时不允许写入', async () => {
  vi.spyOn(appWorkspaceApi, 'readiness').mockResolvedValue({
    forecast: true,
    reports: [],
    objects: [],
    items: [],
  });
  const plan = vi.spyOn(appWorkspaceApi, 'initialization').mockResolvedValue({
    orgId: 'org',
    enabled: false,
    datasets: [
      {
        name: '项目分类',
        objectKey: 'demo.office.category',
        publishedVersion: 1,
        global: true,
        automatic: false,
        populated: true,
        dependencies: [],
      },
      {
        name: '费用承担项目',
        objectKey: 'demo.office.project',
        publishedVersion: 2,
        global: false,
        automatic: false,
        populated: false,
        dependencies: ['demo.office.category'],
      },
    ],
  });
  await render();
  await waitFor(() => expect(segment('投用检查')).toBeDefined());
  await click(segment('投用检查')!);
  await waitFor(() => expect(button('资料初始化')).toBeDefined());
  await click(button('资料初始化')!);
  await waitFor(() => expect(document.body.textContent).toContain('费用承担项目'));
  expect(plan).toHaveBeenCalledWith('demo.office', expect.anything());
  const project = document.querySelector('tr[data-row-key="demo.office.project"]');
  expect(project?.textContent).toContain('项目分类');
  expect(project?.textContent).toContain('暂无记录');
  expect(project?.querySelector('button')?.disabled).toBe(true);
});

it('投用复查先刷新人员任职，已移除的组织不会被重复提交', async () => {
  vi.spyOn(orgApi, 'tree').mockResolvedValue([]);
  vi.spyOn(selector, 'default').mockImplementation(({ onChange, placeholder }) => (
    <button onClick={() => onChange?.({ id: '7', name: '张三' })}>{placeholder}</button>
  ));
  let orgId = '1';
  const user = vi
    .spyOn(authorizationQuery, 'effectivePermissions')
    .mockImplementation(async () => ({
      name: '张三',
      enabled: true,
      administrator: false,
      orgId,
      assignments: [
        {
          orgId,
          orgName: orgId === '1' ? '一部' : '二部',
          primaryAssignment: true,
          archived: false,
          enabled: true,
        },
      ],
      roles: [],
      scopes: [],
      scopeResources: [],
      permissions: [],
    }));
  const readiness = vi.spyOn(appWorkspaceApi, 'readiness').mockImplementation(async (request) => {
    if (request.orgId === '1') throw new Error('任职已变化');
    return {
      forecast: false,
      reports: [],
      objects: [{ key: travel.number, name: travel.name, designId: travel.resourceId }],
      items: [],
    };
  });
  await render();
  await waitFor(() => expect(segment('投用检查')).toBeDefined());
  await click(segment('投用检查')!);
  await waitFor(() => expect(host.textContent).toContain('检查结果'));
  await selectReadiness('检查场景', '新增保存');
  await selectReadiness('检查对象', travel.name);
  await click(button('选择检查人员')!);
  await waitFor(() => expect(host.textContent).toContain('一部（主职）'));
  await click(button('检查')!);
  await waitFor(() => expect(button('重试')).toBeDefined());
  orgId = '2';
  await click(button('重试')!);
  await waitFor(() => expect(host.textContent).toContain('二部（主职）'));
  expect(user).toHaveBeenCalledTimes(2);
  expect(readiness).toHaveBeenCalledTimes(2);
  await click(button('检查')!);
  await waitFor(() =>
    expect(readiness).toHaveBeenLastCalledWith(
      expect.objectContaining({
        userId: '7',
        orgId: '2',
        objectKey: travel.number,
        scenario: 'CREATE',
      }),
      expect.anything(),
    ),
  );
});

it('切换控件排在命令之前，菜单编排按主要、辅助和危险操作分组', async () => {
  vi.spyOn(appWorkspaceApi, 'menus').mockResolvedValue(navigation);
  await render();
  await waitFor(() => expect(segment('菜单编排')).toBeDefined());
  expect(
    host.querySelector('.sm-list-filter-summary')?.querySelector('button, input, label'),
  ).toBeNull();
  await click(segment('菜单编排')!);
  await waitFor(() => expect(button('预览菜单')).toBeDefined());
  const toolbar = host.querySelector('.sm-list-toolbar')!;
  expect(toolbar.firstElementChild?.textContent).toContain('当前编排');
  expect([...toolbar.querySelectorAll('button')].map((item) => item.textContent)).toEqual([
    '新建分组',
    '添加页面',
    '保存草稿',
    '应用菜单',
    '预览菜单',
    '刷新',
    '放弃草稿',
  ]);
  expect(button('放弃草稿')?.classList.contains('ant-btn-dangerous')).toBe(true);
});

it('只能查看菜单时保留预览和刷新，隐藏写命令及逐行操作', async () => {
  client.setQueryData(
    ['current-user-permissions', menuAccess.prefix],
    [menuAccess.permissions.list, menuAccess.permissions.detail],
  );
  vi.spyOn(appWorkspaceApi, 'menus').mockResolvedValue(navigation);
  await render();
  await waitFor(() => expect(segment('菜单编排')).toBeDefined());
  await click(segment('菜单编排')!);
  await waitFor(() => expect(button('预览菜单')).toBeDefined());
  expect(
    [...host.querySelectorAll('.sm-list-toolbar button')].map((item) => item.textContent),
  ).toEqual(['预览菜单', '刷新']);
  expect(button('停用')).toBeUndefined();
  expect(button('expense')).toBeUndefined();
  expect(host.textContent).toContain('报销菜单');
});

it('切换工作台分区始终沿用应用开发列表页签标题', async () => {
  vi.spyOn(appWorkspaceApi, 'menus').mockResolvedValue(navigation);
  vi.spyOn(appWorkspaceApi, 'extensions').mockResolvedValue({ extensions: [], bindings: [] });
  await render();
  await waitFor(() => expect(tabTitle).toHaveBeenCalledWith('应用开发列表'));
  await click(segment('菜单编排')!);
  await waitFor(() => expect(button('预览菜单')).toBeDefined());
  await click(segment('版本与影响')!);
  await click(segment('插件与脚本')!);
  await click(segment('资源')!);
  expect(new Set(tabTitle.mock.calls.map(([title]) => title))).toEqual(new Set(['应用开发列表']));
});

it.each([true, false])(
  '根据方案安装记录限制菜单绑定，显示和位置仍可调整（受管 %s）',
  async (installed) => {
    const feature = {
      id: '88',
      number: 'demo/office/expense',
      featureKey: 'demo/office/expense',
      name: '差旅报销',
      billObjectKey: 'demo.office.expense',
      billName: '差旅报销',
    };
    const menu = {
      ...navigation.live[0]!.menu,
      featureId: feature.id,
      component: feature.featureKey,
      targetType: 'INTERNAL_PAGE' as const,
      path: '/' + feature.featureKey,
    };
    vi.spyOn(appWorkspaceApi, 'menus').mockResolvedValue({
      ...navigation,
      features: [feature],
      live: [{ menu, enabled: true }],
      installedMenuIds: installed ? ['18'] : ['21'],
    });
    await render();
    await waitFor(() => expect(segment('菜单编排')).toBeDefined());
    await click(segment('菜单编排')!);
    await waitFor(() => expect(button('expense')).toBeDefined());
    await click(button('expense')!);
    await waitFor(() => expect(document.querySelector('input#name')).not.toBeNull());
    expect(document.body.textContent?.includes('此入口由应用方案安装')).toBe(installed);
    for (const id of ['feature', 'permission', 'targetType', 'component']) {
      expect(document.querySelector<HTMLInputElement>('input#' + id)?.disabled, id).toBe(installed);
    }
    for (const id of ['name', 'parentNumber', 'sort']) {
      expect(document.querySelector<HTMLInputElement>('input#' + id)?.disabled, id).toBe(false);
    }
  },
);

it('没有可见菜单时预览仅显示一处空态，切换变更明细沿用固定正文', async () => {
  vi.spyOn(appWorkspaceApi, 'menus').mockResolvedValue({ ...navigation, live: [] });
  await render();
  await waitFor(() => expect(segment('菜单编排')).toBeDefined());
  await click(segment('菜单编排')!);
  await waitFor(() => expect(button('预览菜单')).toBeDefined());
  await click(button('预览菜单')!);
  await waitFor(() => expect(segment('变更明细')).toBeDefined());
  const content = document.querySelector('.sm-app-modal--body-fixed .sm-app-modal-content');
  expect(content?.textContent).toContain('暂无可预览的菜单');
  expect(content?.textContent).not.toContain('选择页面查看目标');
  await click(segment('变更明细')!);
  expect(content?.textContent).toContain('与已应用菜单一致');
});

it('菜单编排可在初次加载失败后重试，按版本保存并应用，不提前变更线上菜单', async () => {
  const menus = vi
    .spyOn(appWorkspaceApi, 'menus')
    .mockRejectedValueOnce(new Error('目录不可用'))
    .mockResolvedValue(navigation);
  const save = vi.spyOn(appWorkspaceApi, 'saveMenus').mockImplementation(async (form) => {
    menus.mockResolvedValue({ ...navigation, id: '123', version: 0, draft: form.items });
  });
  const apply = vi.spyOn(appWorkspaceApi, 'applyMenus').mockImplementation(async () => {
    menus.mockResolvedValue({
      ...navigation,
      baseline: '1/18.1',
      live: [{ ...navigation.live[0]!, enabled: false }],
    });
  });
  await render();
  await waitFor(() => expect(segment('菜单编排')).toBeDefined());
  await click(segment('菜单编排')!);
  await waitFor(() => expect(button('重试')).toBeDefined());
  await click(button('重试')!);
  await waitFor(() => expect(button('停用')).toBeDefined());
  expect(
    [...host.querySelectorAll('tr[data-row-key="expense"] td')].map((cell) => cell.textContent),
  ).toEqual(expect.arrayContaining(['报销菜单', 'expense']));
  await click(button('停用')!);
  expect(button('应用菜单')!.disabled).toBe(true);
  await click(button('保存草稿')!);
  await waitFor(() => expect(button('应用菜单')?.disabled).toBe(false));
  expect(save).toHaveBeenCalledWith(
    expect.objectContaining({
      application: travel.application,
      baseline: navigation.baseline,
      items: [{ ...navigation.live[0], enabled: false }],
    }),
  );
  expect(apply).not.toHaveBeenCalled();
  await click(segment('已应用菜单')!);
  expect(button('停用')).toBeUndefined();
  expect(button('放弃草稿')).toBeUndefined();
  expect(button('应用菜单')).toBeUndefined();
  await click(segment('当前编排')!);
  await click(button('应用菜单')!);
  await waitFor(() => expect(document.body.textContent).toContain('影响 3 条快速发起配置'));
  await click(button('确定')!);
  await waitFor(() =>
    expect(apply).toHaveBeenCalledWith({ application: travel.application, id: '123', version: 0 }),
  );
  await waitFor(() => expect(host.textContent).not.toContain('待应用'));
  expect(button('应用菜单')!.disabled).toBe(true);
  expect(button('启用')).toBeDefined();
});

it.each(['应用菜单', '放弃草稿'])('%s确认期间换版仍只提交原草稿标识和版本', async (label) => {
  const original = { ...navigation, id: '121', version: 1, draft: navigation.live };
  const menus = vi.spyOn(appWorkspaceApi, 'menus').mockResolvedValue(original);
  const command = vi
    .spyOn(appWorkspaceApi, label === '应用菜单' ? 'applyMenus' : 'discardMenus')
    .mockResolvedValue(undefined);
  await render();
  await waitFor(() => expect(segment('菜单编排')).toBeDefined());
  await click(segment('菜单编排')!);
  await waitFor(() => expect(button(label)?.disabled).toBe(false));
  await click(button(label)!);
  await waitFor(() => expect(button('确定')).toBeDefined());
  menus.mockResolvedValue({
    ...original,
    version: 2,
    draft: [{ ...navigation.live[0]!, enabled: false }],
  });
  await act(async () => {
    await client.refetchQueries({ predicate: ({ queryKey }) => queryKey.includes('navigation') });
  });
  await waitFor(() => expect(button('启用')).toBeDefined());
  await click(button('确定')!);
  await waitFor(() => expect(command).toHaveBeenCalledOnce());
  expect(command).toHaveBeenCalledWith({ application: travel.application, id: '121', version: 1 });
});

it('目录权限与工作台入口权限分开校验，不显示无权访问的目录命令', async () => {
  client.setQueryData(['current-user-permissions', appAccess.prefix], []);
  client.setQueryData(['current-user-permissions', menuAccess.prefix], []);
  await render();
  await waitFor(() => expect(row(travel)).not.toBeNull());
  expect(button('新建应用')).toBeUndefined();
  expect(button('应用设置')).toBeUndefined();
  expect(segment('菜单编排')).toBeUndefined();
});

it('从可添加页面启用默认入口时沿用已登记菜单，目录后台变化也不覆盖本地草稿', async () => {
  const original = {
    ...navigation.live[0]!.menu,
    targetType: 'INTERNAL_PAGE' as const,
    component: 'demo/office/expense',
  };
  vi.spyOn(appWorkspaceApi, 'menus').mockResolvedValue({
    ...navigation,
    live: [{ menu: original, enabled: false }],
  });
  const save = vi.spyOn(appWorkspaceApi, 'saveMenus').mockResolvedValue(undefined);
  await render();
  await waitFor(() => expect(segment('菜单编排')).toBeDefined());
  await click(segment('菜单编排')!);
  await waitFor(() => expect(segment('可添加页面')).toBeDefined());
  await click(segment('可添加页面')!);
  expect(host.textContent).toContain(original.component);
  await click(button('启用')!);
  expect(host.textContent).toContain('未保存');
  await render(true, { intent: 'readiness', revision: 'draft', application: related.application });
  await waitFor(() => expect(document.body.textContent).toContain('请先完成当前编辑'));
  expect(button('保存草稿')?.disabled).toBe(false);
  const first = (await appWorkspaceApi.catalog(new AbortController().signal))[0]!;
  vi.mocked(appWorkspaceApi.catalog).mockResolvedValue([first]);
  await act(async () => {
    await client.refetchQueries({ predicate: (query) => query.queryKey.at(-1) === 'catalog' });
  });
  expect(button('保存草稿')?.disabled).toBe(false);
  await click(button('保存草稿')!);
  await waitFor(() =>
    expect(save).toHaveBeenCalledWith(
      expect.objectContaining({
        items: [{ menu: original, enabled: true }],
      }),
    ),
  );
});

it.each(['菜单', '目录', '权限'])('%s查询阻断后恢复未保存的编排和原始版本', async (source) => {
  const menus = vi.spyOn(appWorkspaceApi, 'menus').mockResolvedValue(navigation);
  const save = vi.spyOn(appWorkspaceApi, 'saveMenus').mockResolvedValue(undefined);
  const permissions = vi.spyOn(userApi, 'getCurrentPermissions').mockResolvedValue(['*']);
  await render();
  await waitFor(() => expect(segment('菜单编排')).toBeDefined());
  await click(segment('菜单编排')!);
  await waitFor(() => expect(button('停用')).toBeDefined());
  await click(button('停用')!);
  const denied = new ApiError({ source: 'HTTP', httpStatus: 403, message: '无权读取' });
  if (source === '菜单') menus.mockRejectedValueOnce(denied);
  if (source === '目录') vi.mocked(appWorkspaceApi.catalog).mockRejectedValueOnce(denied);
  if (source === '权限') permissions.mockRejectedValueOnce(new Error('权限查询失败'));
  await act(async () => {
    await client.refetchQueries({
      predicate: ({ queryKey }) => {
        if (source === '菜单') return queryKey.includes('navigation');
        if (source === '目录') return queryKey.at(-1) === 'catalog';
        return queryKey[0] === 'current-user-permissions' && queryKey[1] === menuAccess.prefix;
      },
    });
  });
  await waitFor(() => expect(button('重试')).toBeDefined());
  expect(button('保存草稿')).toBeUndefined();
  menus.mockResolvedValue({ ...navigation, baseline: '1/18.1' });
  await click(button('重试')!);
  await waitFor(() => expect(button('保存草稿')?.disabled).toBe(false));
  await click(button('保存草稿')!);
  await waitFor(() =>
    expect(save).toHaveBeenCalledWith(
      expect.objectContaining({
        application: travel.application,
        baseline: navigation.baseline,
        items: [{ ...navigation.live[0], enabled: false }],
      }),
    ),
  );
});

const appField = (name: string) =>
  document.querySelector<HTMLInputElement>('.sm-modal-edit input[id$="_' + name + '"]');

async function fillAppField(field: string, value: string) {
  await act(async () => {
    const input = appField(field)!;
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, value);
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
}

it('应用设置在后台换版后提示并保留当前输入和原版本', async () => {
  const detail = {
    id: '1',
    name: '办公',
    number: 'office',
    version: 3,
    enabled: true,
    domain: { id: '11', name: '演示', number: 'demo' },
    seq: 20,
    icon: '',
    iconColor: '#123456',
    description: '',
  };
  vi.spyOn(appApi, 'detail').mockResolvedValue(detail);
  const save = vi.spyOn(appApi, 'save').mockResolvedValue(detail.id);
  await render();
  await waitFor(() => expect(button('应用设置')).toBeDefined());
  await click(button('应用设置')!);
  await waitFor(() => expect(appField('name')?.value).toBe(detail.name));
  await fillAppField('name', '我的办公');
  await act(async () => {
    client.setQueryData(appQueryKeys.detail(detail.id), { ...detail, name: '新办公', version: 4 });
  });
  await waitFor(() => expect(document.body.textContent).toContain('已发生变化'));
  expect(appField('name')?.value).toBe('我的办公');
  await click(button('保存')!);
  await waitFor(() =>
    expect(save).toHaveBeenCalledWith(
      expect.objectContaining({
        id: detail.id,
        version: 3,
        name: '我的办公',
      }),
    ),
  );
});

it('新建应用预选当前领域，刷新后定位开发中应用，并使用服务器版本上线', async () => {
  const catalog = vi.mocked(appWorkspaceApi.catalog);
  const original = await catalog(new AbortController().signal);
  const created = {
    ...original[0]!,
    id: '88',
    app: 'verify',
    appName: '验证应用',
    managed: true,
    enabled: false,
  };
  const create = vi.spyOn(appWorkspaceApi, 'createApp').mockImplementation(async () => {
    catalog.mockResolvedValue([...original, created]);
    return created.id;
  });
  const launch = vi.spyOn(appWorkspaceApi, 'changeStatus').mockImplementation(async () => {
    catalog.mockResolvedValue([
      ...original,
      { ...created, enabled: true, launched: true, version: 1 },
    ]);
    return false;
  });
  await render();
  await waitFor(() => expect(button('新建应用')).toBeDefined());
  await click(button('新建应用')!);
  await waitFor(() =>
    expect(document.querySelector('[role="dialog"]')?.textContent).toContain('新建应用'),
  );
  await waitFor(() => expect(appField('number')).not.toBeNull());
  await fillAppField('number', created.app);
  await fillAppField('name', created.appName);
  await click(button('保存')!);
  await waitFor(() =>
    expect(create).toHaveBeenCalledWith(
      expect.objectContaining({
        name: created.appName,
        number: created.app,
        domainId: created.domainId,
      }),
    ),
  );
  await waitFor(() => expect(button('上线')).toBeDefined());
  expect(host.textContent).toContain('开发中');
  expect(button('打开应用')).toBeUndefined();
  await click(button('上线')!);
  await waitFor(() =>
    expect(
      [...document.querySelectorAll('button')].filter((item) => item.textContent === '上线'),
    ).toHaveLength(2),
  );
  await click(
    [...document.querySelectorAll('button')].filter((item) => item.textContent === '上线').at(-1)!,
  );
  await waitFor(() =>
    expect(launch).toHaveBeenCalledWith({ id: '88', version: 0, enabled: true }, expect.anything()),
  );
  await waitFor(() => expect(button('打开应用')).toBeDefined());
  const commands = [...host.querySelectorAll('.sm-workspace-header button')];
  expect(commands.at(-1)?.textContent).toBe('下线');
  expect(commands.at(-1)?.classList.contains('ant-btn-dangerous')).toBe(true);
});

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

it('使用已发布版本配置字段权限，保存只发送受管字段和两类角色 ID', async () => {
  const grant = {
    fieldId: 'subject',
    key: 'subject',
    entityName: '单头',
    name: '主题',
    managed: false,
    readers: [],
    writers: [],
  };
  const protectedField = {
    ...grant,
    fieldId: 'amount',
    key: 'amount',
    name: '金额',
    managed: true,
    readers: ['51'],
    writers: ['52'],
  };
  const access = {
    objectKey: travel.number,
    publishedVersion: 2,
    version: 3,
    fields: [grant, protectedField],
    roles: [
      { id: '51', number: 'AP', name: '申请' },
      { id: '52', number: 'AC', name: '会计' },
    ],
  };
  vi.spyOn(billDesignApi, 'fieldAccess').mockResolvedValue(access);
  const save = vi.spyOn(billDesignApi, 'saveFieldAccess').mockResolvedValue(access);
  await render();
  await waitFor(() => expect(row(travel)).not.toBeNull());
  await click(row(travel)!);
  await click(button('字段权限')!);
  const checkbox = () =>
    document.querySelector<HTMLInputElement>('input[aria-label="主题按角色授权"]');
  await waitFor(() => expect(checkbox()).not.toBeNull());
  await click(checkbox()!);
  await click(button('保存')!);
  await waitFor(() => expect(document.body.textContent).toContain('1 个仅内置管理员可访问'));
  await click(
    [...document.querySelectorAll('button')].findLast((item) => item.textContent === '保存')!,
  );
  await waitFor(() =>
    expect(save).toHaveBeenCalledWith(
      {
        objectKey: travel.number,
        publishedVersion: 2,
        version: 3,
        fields: [
          { fieldId: 'subject', readers: [], writers: [] },
          { fieldId: 'amount', readers: ['51'], writers: ['52'] },
        ],
      },
      expect.anything(),
    ),
  );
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

it('制作方案先查看本应用方案并携带当前分组及已发布资源，不改变归组', async () => {
  await render();
  await waitFor(() => expect(row(travel)).not.toBeNull());
  await click(group('差旅')!);
  await waitFor(() => expect(row(travel)).not.toBeNull());
  await click(row(travel)!);
  await click(button('制作方案')!);
  expect(navigate).toHaveBeenLastCalledWith({
    intent: 'compose',
    application: travel.application,
    composeKinds: 'BILL,RULE,REPORT',
    composeGroup: travelGroup.id,
    composeGroupName: travelGroup.name,
    composeKind: 'BILL',
    composeKey: travel.number,
    composeName: travel.name,
  });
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
