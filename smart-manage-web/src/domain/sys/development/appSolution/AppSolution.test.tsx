// @vitest-environment jsdom
import { act, lazy, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { App, ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import request from '@/api/request';
import { ApiError } from '@/api/ApiError';
import { OperationConfirmProvider } from '@/domain/common/component/OperationConfirmProvider';
import * as fileDownload from '@/domain/common/dataExchange/fileDownload';
import { orgQueryKeys } from '@/domain/sys/base/org/queryKeys';
import { OperationType } from '@/domain/common/page/types';
import * as domainViews from '@/domain/common/registry/domainExtensions';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { componentRegistry } from '@/domain/common/registry/componentRegistry';
import { useUserStore } from '@/stores/user';
import { useWorkbenchStore } from '@/stores/workbench';
import * as navigation from '@/services/navigationService';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import * as applications from '@/domain/sys/base/app/api';
import { appQueryKeys } from '@/domain/sys/base/app/queryKeys';
import { menuAccess } from '@/domain/sys/base/menu/permissions';
import { menuQueryKeys } from '@/domain/sys/base/menu/queryKeys';
import { permissionQueryKeys } from '@/domain/sys/base/permission/queryKeys';
import { roleQueryKeys } from '@/domain/sys/base/role/queryKeys';
import { quickLaunchQueryKeys } from '@/domain/sys/base/user/quickLaunchApi';
import { appAccess } from '@/domain/sys/base/app/permissions';
import { billObjectAccess } from '../billObject/permissions';
import { billConversionAccess } from '../billConversion/permissions';
import { printApi } from '../billPrint/api';
import { billDesignAccess } from '../billDesign/permissions';
import { appWorkspaceApi } from '../appWorkspace/api';
import { appWorkspaceAccess } from '../appWorkspace/permissions';
import workspacePages from '../appWorkspace/pageRegistration';
import { billDesignApi } from '../billDesign/api';
import { billDesignKeys } from '../billDesign/queryKeys';
import { newDefinition } from '../billDesign/model';
import { billQueryKeys } from '../billRuntime/queryKeys';
import { appSolutionApi } from './api';
import AppSolutionEditPage from './AppSolutionEditPage';
import AppSolutionListPage from './AppSolutionListPage';
import { CandidateDialog } from './review/CandidateDialog';
import { ReviewTabs } from './review/ReviewTabs';
import type { Candidate, Review, Route } from './review/types';
import { InstallDialog } from './InstallDialog';
import { ExecutionDialog } from './ExecutionDialog';
import { ResultDetails } from './PlanDetails';
import { refreshInstallation } from './installCache';
import { appSolutionAccess } from './permissions';
import { appSolutionKeys } from './queryKeys';
import type { Detail, Plan, Run } from './types';

const app = {
  appNumber: 'development',
  title: '应用方案',
  active: true,
  componentKey: componentKeys.appSolution,
  tabKey: '方案',
};
const info = { number: 'trip', name: '差旅方案', application: 'demo.office' };
const release = { release: '1.0.0', digest: 'digest', createTime: '2026-01-05 14:00:00' };
const travel = { key: 'demo.office.travel', name: '出差申请', changed: false, version: 8 };
const expense = { key: 'demo.office.expense', name: '报销单', changed: false, version: 3 };
const rule = {
  key: 'createExpense',
  name: '生成报销',
  source: travel.key,
  target: expense.key,
  version: 4,
  changed: false,
};
const solution: Detail = {
  ...info,
  previousVersions: {},
  id: '9007199254740993',
  version: 6,
  latest: release.release,
  updateTime: release.createTime,
  bills: [travel.key, expense.key],
  rules: [rule.key],
  reports: [],
  releases: [release],
};
const first = { key: rule.key, name: '出差审批', version: 1, source: travel.key, rules: [] };
const second = { ...first, version: 2, rules: [rule.key] };
const run: Run = {
  ...info,
  ...release,
  status: 'SUCCESS',
  message: '完成安装',
  requestId: 'request',
  items: [
    {
      kind: 'BILL',
      key: travel.key,
      name: travel.name,
      changes: ['创建表 t_demo_travel'],
      sourceVersion: 8,
      previousVersion: 0,
      version: 1,
      action: 'CREATE',
    },
  ],
};

let root: Root;
let host: HTMLDivElement;
let client: QueryClient;
let plan: Plan;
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
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  for (const access of [
    appWorkspaceAccess,
    menuAccess,
    appAccess,
    billObjectAccess,
    billConversionAccess,
  ])
    client.setQueryData(['current-user-permissions', access.prefix], []);
  for (const access of [appSolutionAccess, billDesignAccess])
    client.setQueryData(['current-user-permissions', access.prefix], ['*']);
  client.setQueryData(appSolutionKeys.catalog(), {
    bills: [travel, expense],
    rules: [rule],
    reports: [],
    flows: [],
  });
  client.setQueryData(appSolutionKeys.detail(solution.id), solution);
  client.setQueryData(billDesignKeys.catalog(), {
    apps: [{ domain: 'demo', app: 'office', name: '办公样板' }],
    plugins: [],
  });
  plan = {
    ...info,
    ...release,
    planId: 'plan',
    readOnly: false,
    impacts: [],
    lineage: 'trip-lineage',
    description: '首次发布差旅单据',
    issues: [],
    items: run.items,
    definitions: [newDefinition('demo.office', 'travel', '出差申请', 't_demo_travel')],
  };
  vi.spyOn(appSolutionApi, 'plan').mockResolvedValue(plan);
  vi.spyOn(applications, 'fetchApps').mockResolvedValue([]);
});
afterEach(async () => {
  await act(async () => root.unmount());
  delete componentRegistry[componentKeys.appWorkspace];
  host.remove();
  client.clear();
  useUserStore.getState().clearUser();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

async function render(node: ReactNode) {
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider
          theme={{ zeroRuntime: true, token: { motion: false } }}
          button={{ autoInsertSpace: false }}
        >
          <App>
            <OperationConfirmProvider>{node}</OperationConfirmProvider>
          </App>
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
}

async function waitFor(check: () => void) {
  await vi.waitFor(
    async () => {
      await act(async () => {
        await new Promise((resolve) => setTimeout(resolve, 0));
      });
      check();
    },
    { timeout: 3000 },
  );
}
function buttons(label: string) {
  return [...document.querySelectorAll('button')].filter(
    (element) => element.textContent?.replaceAll(' ', '') === label,
  );
}
async function click(target: HTMLElement) {
  await act(async () => target.click());
}

async function choosePackage(expected = '创建表 t_demo_travel') {
  const input = document.querySelector<HTMLInputElement>('input[type="file"]')!;
  Object.defineProperty(input, 'files', {
    configurable: true,
    value: [new File(['zip'], 'trip.zip', { type: 'application/zip' })],
  });
  await act(async () => {
    input.dispatchEvent(new Event('change', { bubbles: true }));
  });
  await waitFor(() => expect(document.body.textContent).toContain(expected));
}

it('制作时先查看最近发布版，续发编辑原方案，预选新建与该方案身份无关', async () => {
  const context = {
    application: solution.application,
    intent: 'compose',
    revision: 'r1',
    composeGroup: '10',
    composeGroupName: '差旅',
    composeKind: 'RULE',
    composeKey: rule.key,
    composeName: rule.name,
  };
  const list = vi
    .spyOn(appSolutionApi, 'listPage')
    .mockResolvedValue({ pageNum: 1, pageSize: 20, total: 1, records: [solution] });
  const add = vi.spyOn(useWorkbenchStore.getState(), 'openAddNewTab').mockReturnValue('opened');
  const open = vi.spyOn(useWorkbenchStore.getState(), 'openBillTab').mockReturnValue('opened');
  await render(<AppSolutionListPage {...app} context={context} />);
  await waitFor(() => expect(buttons('续发')).toHaveLength(1));
  expect(list.mock.calls[0]?.[0].application).toBe(solution.application);
  expect(host.textContent).toContain(release.release);
  await click(buttons('续发')[0]!);
  expect(open).toHaveBeenCalledWith(
    app.appNumber,
    componentKeys.appSolutionEdit,
    solution.id,
    OperationType.EDIT,
  );
  for (const [label, mode] of [
    ['按应用新建', 'application'],
    ['按分组新建', 'group'],
    ['从所选资源新建', 'resource'],
  ] as const) {
    await click(buttons(label)[0]!);
    expect(add).toHaveBeenLastCalledWith(app.appNumber, componentKeys.appSolutionEdit, {
      ...context,
      composeMode: mode,
    });
  }
});

it('按分组预选读取可见种类的完整结果，补齐跨组依赖并显示排除原因', async () => {
  const context = {
    application: solution.application,
    composeMode: 'group',
    composeGroup: '10',
    composeGroupName: '差旅',
    composeKinds: 'RULE',
  };
  const list = vi.spyOn(appWorkspaceApi, 'listPage').mockImplementation(async (params) => ({
    pageNum: params.pageNum,
    pageSize: 1,
    total: 2,
    records: [
      {
        application: solution.application,
        kind: 'RULE',
        resourceId: String(params.pageNum),
        number: params.pageNum === 1 ? 'draft' : rule.key,
        name: params.pageNum === 1 ? '未发规则' : rule.name,
        status: params.pageNum === 1 ? 'DRAFT' : 'PUBLISHED',
      },
    ],
  }));
  await render(
    <AppSolutionEditPage
      {...app}
      context={context}
      componentKey={componentKeys.appSolutionEdit}
      operationType={OperationType.ADDNEW}
    />,
  );
  await waitFor(() => expect(host.textContent).toContain(rule.name));
  expect(list).toHaveBeenCalledTimes(2);
  expect(list.mock.calls[1]?.[0]).toMatchObject({
    application: solution.application,
    groupId: '10',
    kind: 'RULE',
    pageNum: 2,
  });
  expect(host.textContent).toContain('单据 2');
  expect(host.textContent).toContain('分组「差旅」');
  const omitted = [...host.querySelectorAll<HTMLElement>('[role="button"]')].find((item) =>
    item.textContent?.includes('未交付项'),
  );
  await click(omitted!);
  expect(host.textContent).toContain('只有草稿');
  expect(host.textContent).toContain('未发规则');
});

it('续发和确认只补列工作台可见的目录外资源，权限收回后移除草稿名称', async () => {
  const authorization = ['current-user-permissions', appWorkspaceAccess.prefix];
  const permissions = appWorkspaceAccess.permissions;
  const list = vi.spyOn(appWorkspaceApi, 'listPage').mockResolvedValue({
    pageNum: 1,
    pageSize: 100,
    total: 2,
    records: [
      {
        application: solution.application,
        kind: 'BILL',
        resourceId: '3',
        number: 'demo.office.new',
        name: '未发布预算申请',
        status: 'DRAFT',
      },
      {
        application: solution.application,
        kind: 'BILL',
        resourceId: '4',
        number: travel.key,
        name: travel.name,
        status: 'PUBLISHED',
      },
    ],
  });
  await renderDetail();
  await waitFor(() => expect(host.textContent).toContain('仅核对方案目录'));
  expect(list).not.toHaveBeenCalled();
  await act(async () => {
    client.setQueryData(authorization, [permissions.list, permissions.catalog, permissions.groups]);
  });
  await waitFor(() => expect(host.textContent).toContain('未交付项（1）'));
  expect(list).toHaveBeenCalledTimes(1);
  expect(list.mock.calls[0]?.[0]).toMatchObject({
    application: solution.application,
    kind: 'BILL',
  });
  await click(buttons('发布版本')[0]!);
  const tab = [...document.querySelectorAll<HTMLElement>('[role="tab"]')].find(
    (item) => item.textContent === '未交付项与现场准备',
  );
  await click(tab!);
  const panel = [...document.querySelectorAll<HTMLElement>('[role="dialog"] [role="button"]')].find(
    (item) => item.textContent?.includes('未交付项（1）'),
  );
  await click(panel!);
  await waitFor(() =>
    expect(document.querySelector('[role="dialog"]')?.textContent).toContain('未发布预算申请'),
  );
  await act(async () => {
    client.setQueryData(authorization, []);
  });
  await waitFor(() => expect(document.body.textContent).not.toContain('未发布预算申请'));
  expect(buttons('确认发布')[0]?.disabled).toBe(false);
});

it('必审单据没有可用流程时可先维护成员，不允许发布，也不显示无权下载的说明', async () => {
  const permissions = appSolutionAccess.permissions;
  client.setQueryData(
    ['current-user-permissions', appSolutionAccess.prefix],
    [permissions.catalog, permissions.detail, permissions.publish, permissions.save],
  );
  client.setQueryData(appSolutionKeys.catalog(), {
    bills: [{ ...travel, workflowEnabled: true }, expense],
    rules: [rule],
    reports: [],
    flows: [],
  });
  await renderDetail();
  await waitFor(() => expect(host.textContent).toContain('请为审批单据选入已发布流程'));
  expect(buttons('发布版本')[0]?.disabled).toBe(true);
  expect(buttons('下载说明')).toHaveLength(0);
  expect(buttons('1.0.0')).toHaveLength(0);
});

it('工作台安装意图按导航修订只自动打开一次', async () => {
  vi.spyOn(appSolutionApi, 'listPage').mockResolvedValue({
    pageNum: 1,
    pageSize: 20,
    total: 0,
    records: [],
  });
  const page = (revision: string) => (
    <AppSolutionListPage
      {...app}
      context={{ revision, intent: 'install', fromApplication: 'demo.repair' }}
    />
  );
  await render(page('1'));
  await waitFor(() => expect(document.body.textContent).toContain('点击或拖入 ZIP'));
  await click(buttons('取消').at(-1)!);
  await render(page('1'));
  await waitFor(() => expect(document.body.textContent).not.toContain('点击或拖入 ZIP'));
  await click(buttons('导入方案包')[0]!);
  await waitFor(() => expect(document.body.textContent).toContain('点击或拖入 ZIP'));
  expect(document.body.textContent).not.toContain('从 demo.repair 打开');
  await click(buttons('取消').at(-1)!);
  await render(page('2'));
  await waitFor(() => expect(document.body.textContent).toContain('点击或拖入 ZIP'));
  expect(document.body.textContent).toContain('从 demo.repair 打开');
  await choosePackage();
  expect(document.body.textContent).toContain(
    '安装目标为 demo.office，与工作台选择的 demo.repair 不同',
  );
});

it('由工作台打开时四类列表都精确限定应用，切换应用重新查询', async () => {
  vi.spyOn(domainViews, 'getDomainView').mockReturnValue(
    lazy(async () => ({ default: () => null })),
  );
  const query = { pageNum: 1, pageSize: 20, total: 0, records: [] };
  const scoped = { revision: '1', application: 'demo.office' };
  const list = vi.spyOn(appSolutionApi, 'listPage').mockResolvedValue(query);
  const candidates = vi.spyOn(appSolutionApi, 'candidatePage').mockResolvedValue(query);
  const installed = vi.spyOn(appSolutionApi, 'installedPage').mockResolvedValue(query);
  const history = vi.spyOn(appSolutionApi, 'historyPage').mockResolvedValue(query);
  await render(<AppSolutionListPage {...app} context={scoped} />);
  await waitFor(() => expect(list.mock.calls[0]?.[0].application).toBe('demo.office'));
  for (const [label, request] of [
    ['审核候选', candidates],
    ['已安装', installed],
    ['执行记录', history],
  ] as const) {
    await click(
      [...host.querySelectorAll<HTMLElement>('label')].find((item) => item.textContent === label)!,
    );
    await waitFor(() => expect(request.mock.calls[0]?.[0].application).toBe('demo.office'));
  }
  await render(
    <AppSolutionListPage {...app} context={{ revision: '2', application: 'demo.other' }} />,
  );
  await waitFor(() => expect(history.mock.calls.at(-1)?.[0].application).toBe('demo.other'));
  await click(host.querySelector<HTMLElement>('.sm-list-filter-summary-tag [role="button"]')!);
  await waitFor(() => expect(history.mock.calls.at(-1)?.[0].application).toBeUndefined());
});

it('从工作台清除方案的应用筛选保留关键词，清除关键词同步还原搜索框', async () => {
  const list = vi.spyOn(appSolutionApi, 'listPage').mockResolvedValue({
    pageNum: 1,
    pageSize: 20,
    total: 0,
    records: [],
  });
  await render(
    <AppSolutionListPage {...app} context={{ revision: '1', application: 'demo.office' }} />,
  );
  await waitFor(() => expect(list.mock.calls.at(-1)?.[0].application).toBe('demo.office'));
  const search = () => host.querySelector<HTMLInputElement>('.sm-list-filter-search input')!;
  const clearFirst = () =>
    click(host.querySelector<HTMLElement>('.sm-list-filter-summary-tag [role="button"]')!);
  await act(async () => {
    const input = search();
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, '差旅');
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
  await act(async () => {
    search().dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', keyCode: 13, bubbles: true }),
    );
  });
  await waitFor(() => expect(list.mock.calls.at(-1)?.[0].keyword).toBe('差旅'));
  await clearFirst();
  await waitFor(() => expect(list.mock.calls.at(-1)?.[0].application).toBeUndefined());
  expect(list.mock.calls.at(-1)?.[0]).toMatchObject({ keyword: '差旅', pageNum: 1 });
  expect(search().value).toBe('差旅');
  await clearFirst();
  await waitFor(() => expect(list.mock.calls.at(-1)?.[0].keyword).toBeUndefined());
  expect(search().value).toBe('');
});

it('方案查询失败时仍可在工具栏切换视图', async () => {
  vi.spyOn(appSolutionApi, 'listPage').mockRejectedValue(new Error('方案加载失败'));
  vi.spyOn(appSolutionApi, 'historyPage').mockResolvedValue({
    pageNum: 1,
    pageSize: 20,
    total: 1,
    records: [run],
  });
  await render(<AppSolutionListPage {...app} />);
  await waitFor(() => expect(buttons('重试')).toHaveLength(1));
  const history = Array.from(host.querySelectorAll<HTMLElement>('.sm-list-toolbar label')).find(
    (label) => label.textContent === '执行记录',
  );
  expect(history).toBeDefined();
  await click(history!);
  await waitFor(() => expect(host.textContent).toContain('完成安装'));
  expect(host.querySelector('.sm-list-toolbar')?.textContent).toMatch(/方案管理.*执行记录.*刷新/);
});

it('方案管理、已安装和执行记录分别按视图查询', async () => {
  const page = { pageNum: 1, pageSize: 20, total: 1 };
  vi.spyOn(appSolutionApi, 'listPage').mockResolvedValue({ ...page, records: [solution] });
  vi.spyOn(appSolutionApi, 'installedPage').mockResolvedValue({
    ...page,
    records: [{ ...run, updateTime: solution.updateTime, name: '已安装差旅' }],
  });
  vi.spyOn(appSolutionApi, 'historyPage').mockResolvedValue({ ...page, records: [run] });
  await render(<AppSolutionListPage {...app} />);
  await waitFor(() => expect(host.textContent).toContain('差旅方案'));
  for (const [label, expected] of [
    ['已安装', '已安装差旅'],
    ['执行记录', '完成安装'],
  ] as const) {
    await click(
      [...host.querySelectorAll<HTMLElement>('label')].find(
        (element) => element.textContent === label,
      )!,
    );
    await waitFor(() => expect(host.textContent).toContain(expected));
    expect(buttons('新增')).toHaveLength(0);
  }
});

it.each([true, false])(
  '开发工作台新建方案预填应用，成员范围锁定，首次保存归组 %s',
  async (assign) => {
    const context = { application: solution.application, workspaceGroupId: '9007199254740993' };
    const save = vi.spyOn(appSolutionApi, 'save').mockResolvedValue(solution);
    await render(
      <AppSolutionEditPage
        {...app}
        context={context}
        componentKey={componentKeys.appSolutionEdit}
        operationType={OperationType.ADDNEW}
      />,
    );
    expect(host.textContent).toContain('办公样板');
    for (const [field, value] of [
      ['number', solution.number],
      ['name', solution.name],
    ] as const) {
      const input = host.querySelector<HTMLInputElement>('input[id$="_' + field + '"]')!;
      act(() => {
        Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
          input,
          value,
        );
        input.dispatchEvent(new Event('input', { bubbles: true }));
      });
    }
    await click(buttons('选择成员')[0]!);
    const candidate = () =>
      document.querySelector<HTMLElement>('tr[data-row-key="BILL:demo.office.travel"]');
    await waitFor(() => expect(candidate()).toBeTruthy());
    await click(candidate()!);
    await click(buttons('确定').at(-1)!);
    const choice = host.querySelector<HTMLInputElement>('input[aria-label="归入所选分组"]')!;
    expect(choice.checked).toBe(true);
    if (!assign) await click(choice);
    await click(buttons('保存')[0]!);
    await waitFor(() =>
      expect(save.mock.calls[0]?.[0]).toMatchObject({
        ...context,
        workspaceGroupId: assign ? context.workspaceGroupId : undefined,
        bills: [travel.key],
      }),
    );
  },
);

function renderDetail() {
  return render(
    <AppSolutionEditPage
      {...app}
      billId={solution.id}
      operationType={OperationType.EDIT}
      componentKey={componentKeys.appSolutionEdit}
    />,
  );
}

it('引用资料可保留为包外依赖，主动加入时同时选取项目与分类并正常保存', async () => {
  const category = {
    key: 'demo.office.category',
    name: '项目分类',
    changed: false,
    version: 1,
    objectKind: 'MASTER_DATA',
  };
  const project = {
    ...category,
    key: 'demo.office.project',
    name: '费用承担项目',
    references: [category.key],
  };
  client.setQueryData(appSolutionKeys.catalog(), {
    bills: [category, project, { ...travel, references: [project.key] }, expense],
    rules: [rule],
    reports: [],
    flows: [],
  });
  const updated = {
    ...solution,
    version: 7,
    bills: [...solution.bills, project.key, category.key],
  };
  const save = vi.spyOn(appSolutionApi, 'save').mockResolvedValue(updated);
  vi.spyOn(appSolutionApi, 'detail').mockResolvedValue(updated);
  await renderDetail();
  await waitFor(() => expect(buttons('加入依赖资料（2）')).toHaveLength(1));
  expect(host.querySelector('tr[data-row-key="BILL:demo.office.project"]')).toBeNull();
  await click(buttons('加入依赖资料（2）')[0]!);
  await waitFor(() => expect(host.textContent).toContain('基础资料 2'));
  expect(host.querySelector('tr[data-row-key="BILL:demo.office.project"]')?.textContent).toContain(
    '项目分类',
  );
  expect(buttons('加入依赖资料（2）')).toHaveLength(0);
  await click(buttons('保存')[0]!);
  await waitFor(() =>
    expect(save.mock.calls[0]?.[0]).toMatchObject({ bills: updated.bills, rules: solution.rules }),
  );
});

it('参照框显式选择发布版，直接换版补齐转换依赖并冻结发布前的保存状态', async () => {
  const initial = { ...solution, bills: [travel.key], rules: [], flows: [] };
  client.setQueryData(appSolutionKeys.catalog(), {
    bills: [travel, expense],
    rules: [rule],
    reports: [],
    flows: [first, second],
  });
  client.setQueryData(appSolutionKeys.detail(solution.id), initial);
  const updated = { ...solution, version: 7, flows: [{ key: second.key, version: 2 }] };
  const save = vi.spyOn(appSolutionApi, 'save').mockResolvedValue(updated);
  vi.spyOn(appSolutionApi, 'detail').mockResolvedValue(updated);
  await renderDetail();
  await click(buttons('选择成员')[0]!);
  const candidate = () =>
    document.querySelector<HTMLElement>('tr[data-row-key="FLOW:createExpense:1"]');
  await waitFor(() => expect(candidate()).toBeTruthy());
  await click(candidate()!);
  await click(buttons('确定').at(-1)!);
  await waitFor(() => expect(host.textContent).toContain('出差审批'));
  expect(host.textContent).not.toContain('生成报销');
  await act(async () => {
    host
      .querySelector('[aria-label="出差审批发布版本"]')!
      .dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
  });
  await click(document.querySelector<HTMLElement>('[title="V2"]')!);
  await waitFor(() => expect(host.textContent).toContain('生成报销'));
  expect(host.textContent).toContain('报销单');
  expect(buttons('发布版本')[0]!.disabled).toBe(true);
  await click(buttons('保存')[0]!);
  await waitFor(() =>
    expect(save.mock.calls[0]?.[0]).toMatchObject({
      flows: updated.flows,
      bills: [travel.key, expense.key],
      rules: [rule.key],
      reports: [],
    }),
  );
});

it('含流程包按成员类型和编码确认版本，流程不随目录改成最新版', async () => {
  const detail = { ...solution, flows: [{ key: first.key, version: 1 }] };
  client.setQueryData(appSolutionKeys.catalog(), {
    bills: [travel, expense],
    rules: [rule],
    reports: [],
    flows: [first, second],
  });
  client.setQueryData(appSolutionKeys.detail(solution.id), detail);
  const publish = vi.spyOn(appSolutionApi, 'publish').mockResolvedValue(detail);
  vi.spyOn(appSolutionApi, 'detail').mockResolvedValue(detail);
  await renderDetail();
  await click(buttons('发布版本')[0]!);
  expect(document.body.textContent).toContain('createExpense · V1');
  const input = document.querySelector<HTMLInputElement>('input[id$="release"]')!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, '1.1.0');
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
  await click(buttons('确认发布')[0]!);
  await waitFor(() =>
    expect(publish.mock.calls[0]?.[0].versions).toEqual({
      'BILL:demo.office.travel': 8,
      'BILL:demo.office.expense': 3,
      'RULE:createExpense': 4,
      'FLOW:createExpense': 1,
    }),
  );
});

it('安装预检展开字段回填计划，不显示样例，缺少回填授权时阻止执行', async () => {
  const evolution = {
    steps: [
      {
        sectionId: 'head',
        fieldId: 'tripType',
        name: '出差类型',
        key: 'tripType',
        tableName: 't_demo_travel',
        kind: 'BACKFILL' as const,
        description: '按资料编码补齐',
        affected: 4,
        passed: 4,
        samples: ['不可见的业务值'],
      },
    ],
    fills: [],
    fingerprint: 'test',
    issues: [],
    changes: [],
  };
  plan.items = plan.items.map((item, index) => (index === 0 ? { ...item, evolution } : item));
  client.setQueryData(
    ['current-user-permissions', billDesignAccess.prefix],
    [billDesignAccess.permissions.catalog],
  );
  await render(<InstallDialog appNumber={app.appNumber} open canInstall onClose={vi.fn()} />);
  await choosePackage();
  expect(document.body.textContent).toContain('当前账号缺少存量数据处理权限');
  expect(document.body.textContent).toContain('1 项存量回填');
  expect(document.body.textContent).toContain('预检发现 1 项问题');
  expect(buttons('安装')[0]?.disabled).toBe(true);
  const row = Array.from(document.querySelectorAll('tr')).find((item) =>
    item.textContent?.includes('存量回填 1 项'),
  );
  await click(row!);
  await waitFor(() => expect(document.body.textContent).toContain('按资料编码补齐'));
  expect(document.body.textContent).not.toContain('不可见的业务值');
});

it('未装配工作流时流程包不显示安装入口，可查看依赖、反向影响和阻断项', async () => {
  plan.readOnly = true;
  plan.planId = '';
  plan.impacts = ['总部的本地报销审批仍绑定原规则'];
  plan.items = [
    ...plan.items,
    {
      kind: 'FLOW',
      name: first.name,
      key: first.key,
      sourceVersion: 1,
      previousVersion: 0,
      version: 0,
      action: 'REVIEW',
      changes: ['出差申请', '审批岗位', '通知节点的接收人'],
    },
  ];
  const install = vi.spyOn(appSolutionApi, 'install');
  await render(<InstallDialog appNumber={app.appNumber} open canInstall onClose={vi.fn()} />);
  await choosePackage();
  expect(document.body.textContent).toContain('仅允许预检');
  expect(document.body.textContent).not.toContain('首次安装预检通过');
  expect(document.body.textContent).toContain('无 → 待核准');
  expect(document.body.textContent).toContain('1 个流程，核准后在安装时切换审批，1 项影响说明');
  expect(document.body.textContent).not.toContain('V0');
  expect(buttons('安装')).toHaveLength(0);
  await click(
    [...document.querySelectorAll<HTMLElement>('[role="tab"]')].find(
      (tab) => tab.textContent === '流程依赖与影响',
    )!,
  );
  await waitFor(() => expect(document.body.textContent).toContain('通知节点的接收人'));
  expect(document.body.textContent).toContain('总部的本地报销审批仍绑定原规则');
  vi.mocked(appSolutionApi.plan).mockResolvedValue({ ...plan, issues: ['目标环境未安装工作流'] });
  await click(buttons('重新预检')[0]!);
  await waitFor(() => expect(document.body.textContent).toContain('目标环境未安装工作流'));
  expect(buttons('安装')).toHaveLength(0);
  expect(install).not.toHaveBeenCalled();
});

it('非管理员访问列表和编辑页时不提供已禁用权限查询的重试操作', async () => {
  useUserStore.getState().clearUser();
  const post = vi.spyOn(request, 'post').mockResolvedValue({ data: { data: [] } });
  await render(<AppSolutionListPage {...app} />);
  expect(host.textContent).toContain('无权访问应用方案');
  expect(buttons('重试')).toHaveLength(0);
  await renderDetail();
  expect(host.textContent).toContain('无权访问应用方案');
  expect(buttons('重试')).toHaveLength(0);
  expect(post).not.toHaveBeenCalled();
});

it('发布历史按方案和历史版本直接下载原始 ZIP 文件流', async () => {
  const archive = new Blob([new Uint8Array([80, 75, 3, 4])], { type: 'application/zip' });
  const post = vi.spyOn(request, 'post').mockResolvedValue({ data: archive });
  const download = vi.spyOn(fileDownload, 'downloadBlob').mockImplementation(() => {});
  await renderDetail();
  await click(buttons('1.0.0')[0]!);
  await waitFor(() => expect(download).toHaveBeenCalledWith(archive, 'trip-1.0.0.zip'));
  expect(post).toHaveBeenCalledWith(
    '/sys/development/app-solution/download',
    { id: solution.id, release: release.release },
    { responseType: 'blob' },
  );
  expect(download.mock.calls[0]![0]).toBe(archive);
  const text = new Blob(['交接说明'], { type: 'text/plain' });
  post.mockResolvedValue({ data: text });
  await click(buttons('下载说明')[0]!);
  await waitFor(() => expect(download).toHaveBeenLastCalledWith(text, 'trip-1.0.0-handover.txt'));
  expect(post).toHaveBeenLastCalledWith(
    '/sys/development/app-solution/download',
    { id: solution.id, release: release.release, handover: true },
    { responseType: 'blob' },
  );
});

it('目录已绑定应用首页时，遗漏首页依赖的报表会阻止发布并标明所缺的报表编码', async () => {
  const directory = {
    owned: true,
    digest: 'new',
    name: '办公',
    menus: [],
    homeVersion: 4,
    homeReports: ['demo.office.totals'],
  };
  client.setQueryData(appSolutionKeys.detail(solution.id), { ...solution, directory });
  await renderDetail();
  await click(buttons('发布版本')[0]!);
  await waitFor(() => expect(document.body.textContent).toContain('应用首页 V4'));
  expect(document.body.textContent).toContain('demo.office.totals');
  expect(buttons('确认发布')[0]?.disabled).toBe(true);
});

it('刷新目录同时取回已应用菜单的摘要，打开发布框后不跟随后台换版', async () => {
  const directory = { owned: true, digest: 'new', name: '更新后的应用', menus: [] };
  let resolveDetail!: (value: Detail) => void;
  const detail = vi.spyOn(appSolutionApi, 'detail').mockReturnValue(
    new Promise<Detail>((resolve) => {
      resolveDetail = resolve;
    }),
  );
  vi.spyOn(appSolutionApi, 'catalog').mockResolvedValue({
    bills: [travel, expense],
    rules: [rule],
    reports: [],
    flows: [],
  });
  vi.spyOn(billDesignApi, 'catalog').mockResolvedValue(
    client.getQueryData<Awaited<ReturnType<typeof billDesignApi.catalog>>>(
      billDesignKeys.catalog(),
    )!,
  );
  await renderDetail();
  await click(buttons('刷新目录')[0]!);
  expect(detail).toHaveBeenCalledOnce();
  await waitFor(() => expect(buttons('发布版本')[0]?.disabled).toBe(true));
  await act(async () => resolveDetail({ ...solution, directory }));
  await waitFor(() => expect(buttons('发布版本')[0]?.disabled).toBe(false));
  await click(buttons('发布版本')[0]!);
  expect(document.body.textContent).toContain('更新后的应用');
  await act(async () => {
    client.setQueryData(appSolutionKeys.detail(solution.id), {
      ...solution,
      directory: { ...directory, name: '后台换版', digest: 'later' },
    });
    await new Promise((resolve) => setTimeout(resolve, 5));
  });
  expect(document.body.textContent).toContain('更新后的应用');
  expect(document.body.textContent).not.toContain('后台换版');
});

it('确认目录与成员使用同一份快照，普通目录包也使用类型键', async () => {
  const menuName = '差旅报销及外出审批管理的异地出差申请';
  const directory = {
    owned: false,
    digest: 'revision',
    name: '办公样板',
    menus: [
      {
        name: menuName,
        number: 'travel',
        permission: 'demo:office:travel:listPage',
        objectKey: travel.key,
        enabled: true,
      },
    ],
  };
  client.setQueryData(appSolutionKeys.detail(solution.id), { ...solution, directory });
  const publish = vi.spyOn(appSolutionApi, 'publish').mockResolvedValue(solution);
  vi.spyOn(appSolutionApi, 'detail').mockResolvedValue(solution);
  await renderDetail();
  await click(buttons('发布版本')[0]!);
  const checkbox = document.querySelector<HTMLInputElement>('.ant-modal input[type=checkbox]')!;
  const dialog = checkbox.closest<HTMLElement>('.sm-app-modal')!;
  const width = dialog.style.width;
  expect(dialog.classList.contains('sm-app-modal--body-fixed')).toBe(true);
  expect(checkbox.checked).toBe(false);
  await click(checkbox);
  expect(dialog.style.width).toBe(width);
  expect(dialog.querySelector(`.sm-app-modal-content td[title="${menuName}"]`)).not.toBeNull();
  expect(buttons('确认发布')[0]!.closest('.sm-app-modal-footer-content')).not.toBeNull();
  expect(document.body.textContent).toContain('demo:office:travel:listPage');
  const input = document.querySelector<HTMLInputElement>('input[id$="release"]')!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, '1.1.0');
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
  await click(buttons('确认发布')[0]!);
  await waitFor(() =>
    expect(publish.mock.calls[0]?.[0]).toMatchObject({
      directoryDigest: 'revision',
      versions: { ['BILL:' + travel.key]: 8, ['BILL:' + expense.key]: 3, ['RULE:' + rule.key]: 4 },
    }),
  );
});

it('成员目录在确认发布时后台刷新，仍按打开弹窗时的成员版本发布', async () => {
  const updated = { ...solution, version: 7, latest: '1.1.0' };
  const publish = vi.spyOn(appSolutionApi, 'publish').mockResolvedValue(updated);
  vi.spyOn(appSolutionApi, 'detail').mockResolvedValue(updated);
  await renderDetail();
  await click(buttons('发布版本')[0]!);
  const input = document.querySelector<HTMLInputElement>('input[id$="release"]')!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, '1.1.0');
    input.dispatchEvent(new Event('input', { bubbles: true }));
    client.setQueryData(appSolutionKeys.catalog(), {
      bills: [{ ...travel, version: 9 }, expense],
      rules: [rule],
      reports: [],
      flows: [],
    });
  });
  await waitFor(() => expect(host.textContent).toContain('V9'));
  await click(buttons('确认发布')[0]!);
  await waitFor(() =>
    expect(publish.mock.calls[0]?.[0]).toEqual({
      id: solution.id,
      version: 6,
      release: '1.1.0',
      description: undefined,
      versions: { [travel.key]: 8, [expense.key]: 3, [rule.key]: 4 },
    }),
  );
});

it('编辑中保留原版本成员，存在未保存修改时不能发布', async () => {
  await renderDetail();
  expect(host.textContent).toContain('生成报销');
  expect(buttons('发布版本')[0]?.disabled).toBe(false);
  const input = host.querySelector<HTMLInputElement>('input[id$="_name"]')!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
      input,
      '手工修订',
    );
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
  expect(buttons('发布版本')[0]?.disabled).toBe(true);
  await act(async () => {
    client.setQueryData(appSolutionKeys.detail(solution.id), {
      ...solution,
      version: 7,
      rules: [],
    });
  });
  await waitFor(() => expect(host.textContent).toContain('已发生变化'));
  expect(host.textContent).toContain('生成报销');
  expect(input.value).toBe('手工修订');
});

function showWorkspaceMenu() {
  componentRegistry[componentKeys.appWorkspace] = workspacePages.find(
    (page) => page.componentKey === componentKeys.appWorkspace,
  )!;
  client.setQueryData(menuQueryKeys.userByApp(app.appNumber), {
    routes: [
      {
        level: 1,
        number: 'app_workspace',
        targetType: 'INTERNAL_PAGE',
        component: componentKeys.appWorkspace,
      },
    ],
  });
  for (const access of [appWorkspaceAccess, menuAccess]) {
    client.setQueryData(['current-user-permissions', access.prefix], ['*']);
  }
}

it('阻断项只凭资源权限开放核对，按方案目标与稳定编码请求模板，过期版本不能进入编辑', async () => {
  showWorkspaceMenu();
  for (const access of [billObjectAccess, billConversionAccess, appAccess])
    client.setQueryData(['current-user-permissions', access.prefix], ['*']);
  const permissions = ['current-user-permissions', appWorkspaceAccess.prefix];
  client.setQueryData(
    permissions,
    Object.values(appWorkspaceAccess.permissions).filter(
      (code) => code !== appWorkspaceAccess.permissions.printTemplates,
    ),
  );
  const compare = vi.spyOn(printApi, 'compare').mockRejectedValue(new Error('模板已被移除'));
  vi.spyOn(appWorkspaceApi, 'reportCatalog').mockResolvedValue({ sources: [], reports: [] });
  const issue = '打印模板含未发布的现场修改';
  const key = plan.application + '.arrival';
  plan.issues = [issue];
  plan.conflicts = [
    { kind: 'PRINT', key, sourceVersion: 2, localVersion: 1, code: 'DRAFT', reason: issue },
  ];
  await render(<InstallDialog appNumber={app.appNumber} open canInstall onClose={vi.fn()} />);
  await choosePackage(issue);
  expect(buttons('核对草稿')).toHaveLength(0);
  expect(compare).not.toHaveBeenCalled();
  await act(async () => {
    client.setQueryData(permissions, ['*']);
  });
  await waitFor(() => expect(buttons('核对草稿')).toHaveLength(1));
  await click(buttons('核对草稿')[0]!);
  await waitFor(() =>
    expect(compare).toHaveBeenCalledWith(plan.application, key, expect.any(AbortSignal)),
  );
  expect(buttons('保存')).toHaveLength(0);
});

it('首次创建需明确确认，展示目录来源与现场变更', async () => {
  plan.directory = {
    create: true,
    activate: false,
    evidence: 'proof',
    changes: [
      {
        name: '出差申请',
        number: 'travel',
        property: '页面',
        incoming: travel.key,
        result: travel.key,
        decision: '新增',
      },
    ],
  };
  const install = vi.spyOn(appSolutionApi, 'install').mockResolvedValue(run);
  vi.spyOn(client, 'invalidateQueries').mockResolvedValue();
  vi.spyOn(client, 'refetchQueries').mockResolvedValue();
  const close = vi.fn();
  const locate = vi.spyOn(useWorkbenchStore.getState(), 'addContentTab').mockReturnValue('opened');
  showWorkspaceMenu();
  await render(<InstallDialog appNumber={app.appNumber} open canInstall onClose={close} />);
  await choosePackage();
  expect(document.body.textContent).toContain('新建，暂不上线');
  expect(buttons('投用检查')).toHaveLength(0);
  const tab = [...document.querySelectorAll<HTMLElement>('[role="tab"]')].find((node) =>
    node.textContent?.includes('应用与菜单'),
  )!;
  await click(tab);
  expect(document.body.textContent).toContain('新建应用');
  const panel = document.getElementById(tab.getAttribute('aria-controls')!)!;
  expect(panel.querySelectorAll(`td[title="${travel.key}"]`)).toHaveLength(2);
  await click(buttons('安装')[0]!);
  expect(install).not.toHaveBeenCalled();
  await click(buttons('创建并安装').at(-1)!);
  await waitFor(() =>
    expect(install.mock.calls[0]?.[0]).toMatchObject({ createApplication: true }),
  );
  await waitFor(() => expect(buttons('投用检查')).toHaveLength(1));
  expect(buttons('进入应用')).toHaveLength(0);
  await click(buttons('投用检查')[0]!);
  expect(locate).toHaveBeenCalledWith(
    app.appNumber,
    expect.objectContaining({
      componentKey: componentKeys.appWorkspace,
      context: { intent: 'readiness', revision: expect.any(String), application: 'demo.office' },
    }),
    'locate',
  );
  expect(close).toHaveBeenCalledOnce();
});

it('已安装记录仅能打开当前用户可见的同领域应用，打开失败时保留结果', async () => {
  const close = vi.fn();
  const enter = vi
    .spyOn(navigation, 'openApp')
    .mockResolvedValueOnce({ status: 'capacity-exceeded' })
    .mockResolvedValue({ status: 'activated' });
  const apps = (domainNumber: string) => [{ appList: [{ domainNumber, number: 'office' }] }];
  client.setQueryData(appQueryKeys.domainApps(), apps('another'));
  await render(<ExecutionDialog appNumber={app.appNumber} run={run} onClose={close} />);
  expect(buttons('投用检查')).toHaveLength(0);
  expect(buttons('进入应用')).toHaveLength(0);
  await act(async () => {
    client.setQueryData(appQueryKeys.domainApps(), apps('demo'));
  });
  await waitFor(() => expect(buttons('进入应用')).toHaveLength(1));
  await click(buttons('进入应用')[0]!);
  expect(enter).toHaveBeenCalledWith('office');
  expect(close).not.toHaveBeenCalled();
  await click(buttons('进入应用')[0]!);
  expect(close).toHaveBeenCalledOnce();
});

it('菜单可见但没有投用检查权限时不提供定位，失败回执不提供业务入口', async () => {
  showWorkspaceMenu();
  client.setQueryData(
    ['current-user-permissions', appWorkspaceAccess.prefix],
    Object.values(appWorkspaceAccess.permissions).filter(
      (code) => code !== appWorkspaceAccess.permissions.readiness,
    ),
  );
  client.setQueryData(appQueryKeys.domainApps(), [
    { appList: [{ domainNumber: 'demo', number: 'office' }] },
  ]);
  await render(<ResultDetails appNumber={app.appNumber} data={run} />);
  expect(buttons('投用检查')).toHaveLength(0);
  expect(buttons('进入应用')).toHaveLength(1);
  await render(<ResultDetails appNumber={app.appNumber} data={{ ...run, status: 'FAILED' }} />);
  expect(buttons('进入应用')).toHaveLength(0);
  expect(buttons('投用检查')).toHaveLength(0);
});

it('只读预检展示阻断项，不能提交有冲突的方案', async () => {
  const requiredWhen = { fieldId: 'purpose', operator: 'NOT_EMPTY' } as const;
  plan.definitions[0]!.entities[0]!.fields = [
    {
      id: 'purpose',
      key: 'purpose',
      column: 'purpose',
      name: '出差事由',
      type: 'TEXT',
      required: true,
    },
    {
      id: 'users',
      key: 'users',
      column: 'users',
      name: '同行人员',
      type: 'MULTI_REFERENCE',
      target: 'USER',
      rules: { minCount: 1, requiredWhen },
    },
    {
      id: 'hotel',
      key: 'hotel',
      column: 'hotel',
      name: '住宿地点',
      type: 'TEXT',
      rules: { requiredWhen },
    },
    {
      id: 'note',
      key: 'note',
      column: 'note',
      name: '备注',
      type: 'TEXT',
      rules: { submitRequired: true },
    },
  ];
  plan.issues.push('出差申请已有本地草稿');
  plan.items = plan.items.map((item) => ({
    ...item,
    changes: [...item.changes, '创建表 t_demo_travel_cost', '创建同行人员关系表'],
  }));
  const install = vi.spyOn(appSolutionApi, 'install');
  await render(<InstallDialog appNumber={app.appNumber} open canInstall onClose={vi.fn()} />);
  await choosePackage();
  expect(document.body.textContent).toContain('出差申请已有本地草稿');
  expect(document.body.textContent).toContain('来源 V8');
  expect(document.body.textContent).toContain('本地 V1');
  expect(document.body.textContent).toContain('trip-lineage');
  expect(document.body.textContent).toContain('首次发布差旅单据');
  expect(document.body.textContent).not.toContain('创建同行人员关系表');
  const resource = [...document.querySelectorAll('tr')].find((row) =>
    row.textContent?.includes('创建表 t_demo_travel'),
  );
  await click(resource!);
  expect(document.body.textContent).toContain('创建同行人员关系表');
  await click(
    [...document.querySelectorAll<HTMLElement>('[role="tab"]')].find(
      (tab) => tab.textContent === '实体与字段',
    )!,
  );
  await waitFor(() => expect(document.body.textContent).toContain('单据头'));
  const entity = [...document.querySelectorAll('tr')].find((row) =>
    row.textContent?.includes('单据头'),
  );
  await click(entity!.querySelector('button')!);
  await waitFor(() => expect(document.body.textContent).toContain('保存必填'));
  const rows = [...document.querySelectorAll('tr')];
  for (const [name, requirement] of [
    ['出差事由', '是'],
    ['同行人员', '是'],
    ['住宿地点', '条件必填'],
    ['备注', '否'],
  ] as const) {
    const field = rows.find((row) => row.cells[0]?.textContent === name);
    expect(field?.lastElementChild?.textContent).toBe(requirement);
  }
  expect(buttons('安装')[0]?.disabled).toBe(true);
  expect(install).not.toHaveBeenCalled();
});

it('纯资料预检展示资料类型与范围', async () => {
  const definition = newDefinition(
    'demo.office',
    'project_category',
    '项目分类',
    't_demo_project_category',
    {
      structure: 'TREE',
      scope: 'ORGANIZATION',
    },
  );
  plan.definitions = [definition];
  plan.items = [
    {
      ...run.items[0]!,
      key: definition.objectKey,
      name: definition.name,
      objectKind: 'MASTER_DATA',
    },
  ];
  await render(<InstallDialog appNumber={app.appNumber} open canInstall onClose={vi.fn()} />);
  await choosePackage();
  await waitFor(() => expect(document.body.textContent).toContain('基础资料'));
  await click(
    [...document.querySelectorAll<HTMLElement>('[role="tab"]')].find(
      (tab) => tab.textContent === '引用与插件',
    )!,
  );
  await waitFor(() => expect(document.body.textContent).toContain('树形资料 · 本组织使用'));
  expect(document.body.textContent).toContain('编码、名称');
});

it('安装后清理包外引用方的候选树缓存', async () => {
  const binding = billQueryKeys.tree(
    'org',
    { objectKey: travel.key, publishedVersion: 8 },
    { fieldId: 'project', list: false },
  );
  client.setQueryData(binding, []);
  await refreshInstallation(client, {
    ...run,
    items: [{ ...run.items[0]!, key: 'demo.office.project', objectKind: 'MASTER_DATA' }],
  });
  expect(client.getQueryState(binding)?.isInvalidated).toBe(true);
});

it('安装失败只刷新执行记录，核对同版也应同步菜单、快速发起、权限与角色授权', async () => {
  const history = appSolutionKeys.view('history');
  const related = [
    menuQueryKeys.userByApp('office'),
    quickLaunchQueryKeys.configuration({ scope: 'APPLICATION', appNumber: 'office' }),
    permissionQueryKeys.list({ pageNum: 1 }),
    roleQueryKeys.permissionWorkspace('manager'),
    roleQueryKeys.dataScopeWorkspace('manager'),
    ['authorization-query', 'usage', 'permission'],
    ['current-user-permissions', 'demo:office:travel'],
  ];
  for (const queryKey of [history, ...related]) client.setQueryData(queryKey, []);
  await refreshInstallation(client, { ...run, status: 'FAILED' });
  expect(client.getQueryState(history)?.isInvalidated).toBe(true);
  for (const queryKey of related) expect(client.getQueryState(queryKey)?.isInvalidated).toBe(false);
  await refreshInstallation(client, { ...run, status: 'UNCHANGED' });
  for (const queryKey of related) expect(client.getQueryState(queryKey)?.isInvalidated).toBe(true);
});

it('安装已回滚且刷新执行记录失败时不提示操作成功', async () => {
  vi.spyOn(appSolutionApi, 'install').mockResolvedValue({
    ...run,
    status: 'FAILED',
    message: '方案已回滚',
  });
  vi.spyOn(client, 'invalidateQueries').mockRejectedValueOnce(new Error());
  await render(<InstallDialog appNumber={app.appNumber} open canInstall onClose={vi.fn()} />);
  await choosePackage();
  await click(buttons('安装')[0]!);
  await click(buttons('安装').at(-1)!);
  await waitFor(() => expect(document.body.textContent).toContain('方案已回滚'));
  expect(document.body.textContent).toContain('安装失败，执行记录刷新失败');
  expect(document.body.textContent).toContain('原计划，未提交');
  expect(document.body.textContent).toContain('计划操作');
  expect(document.body.textContent).not.toContain('执行详情');
  expect(document.body.textContent).not.toContain('操作已成功');
  expect(buttons('重新预检')).toHaveLength(1);
});

it('安装确认框打开后撤权，保留的回调不能执行原命令', async () => {
  const install = vi.spyOn(appSolutionApi, 'install');
  await render(<InstallDialog appNumber={app.appNumber} open canInstall onClose={vi.fn()} />);
  await choosePackage();
  await click(buttons('安装')[0]!);
  await render(
    <InstallDialog appNumber={app.appNumber} open canInstall={false} onClose={vi.fn()} />,
  );
  expect(document.body.textContent).toContain('当前权限仅允许预检');
  await click(buttons('安装').at(-1)!);
  await waitFor(() => expect(document.body.textContent).toContain('安装条件已变化'));
  expect(install).not.toHaveBeenCalled();
});

it('更高版本沿用全部成员时仍须确认切换方案版本', async () => {
  plan.previous = '0.9.0';
  plan.items = plan.items.map((item) => ({ ...item, action: 'KEEP', previousVersion: 1 }));
  await render(<InstallDialog appNumber={app.appNumber} open canInstall onClose={vi.fn()} />);
  await choosePackage('沿用现有资源（1）');
  expect(document.body.textContent).not.toContain('创建表 t_demo_travel');
  const group = Array.from(document.querySelectorAll<HTMLElement>('[role=button]')).find((node) =>
    node.textContent?.includes('沿用现有资源（1）'),
  );
  await click(group!);
  expect(document.body.textContent).toContain('创建表 t_demo_travel');
  await click(buttons('升级')[0]!);
  expect(document.body.textContent).toContain('沿用现有资源并升级方案版本');
});

it('未收到安装响应后重试保留整个请求，成功后不允许重复执行', async () => {
  const install = vi
    .spyOn(appSolutionApi, 'install')
    .mockRejectedValueOnce(new Error())
    .mockRejectedValueOnce(new ApiError({ source: 'API', apiCode: 100403, message: '无权重试' }))
    .mockResolvedValueOnce(run);
  vi.spyOn(client, 'invalidateQueries').mockResolvedValue();
  vi.spyOn(client, 'refetchQueries').mockResolvedValue();
  const dialog = (open: boolean) => (
    <InstallDialog appNumber={app.appNumber} open={open} canInstall onClose={vi.fn()} />
  );
  await render(dialog(true));
  await choosePackage();
  expect(install).not.toHaveBeenCalled();
  await click(buttons('安装')[0]!);
  await click(buttons('安装').at(-1)!);
  await waitFor(() => expect(buttons('重试原请求')).toHaveLength(1));
  // 未收到响应时确认框仍可重试，取消确认并关闭预检后也不能丢弃请求号。
  await click(buttons('取消').at(-1)!);
  const initial = install.mock.calls[0]![0];
  expect(initial).toMatchObject({ content: btoa('zip'), planId: plan.planId });
  expect(document.body.textContent).toContain(initial.requestId);
  await render(dialog(false));
  await render(dialog(true));
  await click(buttons('重试原请求')[0]!);
  await click(buttons('重试').at(-1)!);
  await waitFor(() => expect(install).toHaveBeenCalledTimes(2));
  await click(buttons('取消').at(-1)!);
  expect(document.body.textContent).toContain(initial.requestId);
  await click(buttons('重试原请求')[0]!);
  await click(buttons('重试').at(-1)!);
  await waitFor(() => expect(document.body.textContent).toContain('完成安装'));
  expect(install).toHaveBeenCalledTimes(3);
  expect(install.mock.calls[1]![0]).toEqual(initial);
  expect(install.mock.calls[2]![0]).toEqual(initial);
  expect(buttons('安装')).toHaveLength(0);
  expect(client.invalidateQueries).toHaveBeenCalledWith({
    queryKey: billDesignKeys.all,
    refetchType: 'none',
  });
});

const candidate: Candidate = {
  ...info,
  id: solution.id,
  version: 2,
  lineage: 'travel-identity',
  release: release.release,
  digest: release.digest,
  status: 'DRAFT',
  updateTime: release.createTime,
};
function review(overrides: Partial<Review> = {}): Review {
  client.setQueryData(orgQueryKeys.tree(false), []);
  return {
    candidate,
    plan: { ...plan, readOnly: true, planId: '' },
    settings: { mappings: [], routes: [], samples: [], authorizations: [] },
    flows: [
      {
        code: 'travelReview',
        business: travel.key,
        restricted: false,
        previous: [],
        fields: { estimatedAmount: 'NUMBER' },
        collections: { costs: { amount: 'NUMBER' } },
        conditionLabels: { estimatedAmount: '预计金额' },
        detailLabels: { costs: '预计费用', 'costs.amount': '金额' },
        details: [],
      },
    ],
    references: [],
    bindings: [],
    orgNames: {},
    applicantNames: {},
    details: ['试算命中总部出差方案'],
    seats: ['本地审核岗 · 有效参与人 2 人'],
    trials: [{ index: 1, match: '样例 1 · 审批', notes: ['不执行服务'] }],
    issues: [],
    reviewId: 'confirmed',
    approved: false,
    ...overrides,
  };
}

it('适用方案按单据统计待配置项，完整的新增行或同单据的切换才算已配置', async () => {
  const draft = review();
  const flow = draft.flows[0]!;
  draft.flows.push(
    { ...flow, code: 'travelBackup' },
    { ...flow, code: 'expenseReview', business: expense.key },
  );
  const blank: Route = {
    flow: flow.code,
    name: '',
    scope: 'ORG',
    includeChildren: false,
    priority: 100,
  };
  const all: Route = { ...blank, name: '全部组织', scope: 'ALL', priority: 0 };
  const local: Route = {
    ...blank,
    name: '总部审批',
    flow: 'existingExpense',
    orgId: '22',
    includeChildren: true,
    bindingId: '33',
    bindingVersion: 2,
  };
  const switched = { ...local, flow: 'expenseReview' };
  draft.bindings = [{ route: local, enabled: true, publishedVersion: 1, business: expense.key }];
  async function check(routes: Route[], label: string) {
    await render(
      <ReviewTabs
        value={{ ...draft.settings, routes }}
        review={draft}
        disabled={false}
        stale="flow"
        tab="references"
        setTab={vi.fn()}
        onEdit={vi.fn()}
        catalog={{ apps: [], plugins: [] }}
        issues={[]}
      />,
    );
    expect(host.textContent).toContain('适用方案（' + label + '）');
  }
  await check([blank], '待配置 2');
  await check([{ ...blank, name: '未选组织' }], '待配置 2');
  await check([{ ...all, name: '   ' }, switched], '待配置 1');
  await check([{ ...all, priority: null }, switched], '待配置 1');
  await check([{ ...all, includeChildren: true }, switched], '待配置 1');
  await check([{ ...all, orgId: '22' }, switched], '待配置 1');
  await check([{ ...all, bindingVersion: 0 }, switched], '待配置 1');
  await check([all, { ...switched, bindingVersion: 1 }], '待配置 1');
  await check([{ ...switched, flow: flow.code }], '待配置 2');
  await check([all, switched, switched], '待配置 1');
  await check([all, switched, { ...blank, flow: 'travelBackup' }], '待配置 1');
  await check([all, switched], '2');
});

it('只读预检进入映射，建议不自动提交，试算不能代替保存，重新编辑只发送候选版本', async () => {
  const reference = {
    kind: 'USER' as const,
    number: 'A-01',
    locations: ['出差审批 · 审核', '出差审批 · 抄送'],
    suggestedId: '9007199254740999',
    suggestedName: '张三',
  };
  const empty = review({
    candidate: null,
    references: [reference],
    settings: {
      mappings: [],
      routes: [],
      authorizations: [],
      samples: [
        {
          business: travel.key,
          variables: { estimatedAmount: '100', costs: '[{"amount":"80"},{"amount":"20"}]' },
        },
      ],
    },
    reviewId: '',
    issues: ['请映射人员'],
  });
  empty.flows[0]!.restricted = true;
  const mapped = {
    ...empty.settings,
    mappings: [{ kind: 'USER' as const, number: 'A-01', targetId: reference.suggestedId }],
  };
  const ready = review({
    references: [{ ...reference, targetName: reference.suggestedName }],
    settings: mapped,
  });
  const preview = vi
    .spyOn(appSolutionApi, 'previewCandidate')
    .mockResolvedValueOnce(empty)
    .mockResolvedValue({ ...ready, candidate: null, reviewId: '' });
  const save = vi.spyOn(appSolutionApi, 'saveCandidate').mockResolvedValue(ready);
  const approve = vi.spyOn(appSolutionApi, 'approveCandidate');
  const source = { content: 'ZIP', digest: release.digest };
  await render(<CandidateDialog appNumber={app.appNumber} source={source} onClose={vi.fn()} />);
  await waitFor(() => expect(buttons('采用')).toHaveLength(1));
  expect(document.body.textContent).toContain('环境映射（待处理 1）');
  expect(document.body.textContent).toContain('适用方案（待配置 1）');
  expect(document.body.textContent).toContain('流程与授权（待确认 1）');
  expect(document.body.textContent).toContain('从“审核候选”继续处理');
  expect(preview.mock.calls[0]?.[0]).toEqual({
    content: 'ZIP',
    settings: { mappings: [], routes: [], samples: [], authorizations: [] },
  });
  expect(document.body.textContent).toContain('出差审批 · 抄送');
  expect(save).not.toHaveBeenCalled();
  await click(buttons('采用')[0]!);
  expect(document.body.textContent).toContain('环境映射（1）');
  expect(document.body.textContent).toContain('流程与授权（待核对）');
  await click(buttons('核对并试算')[0]!);
  await waitFor(() => expect(document.body.textContent).toContain('试算命中总部出差方案'));
  expect(document.body.textContent).toContain('预计金额 100、预计费用（2 行）金额 80 / 金额 20');
  expect(preview.mock.calls[1]?.[0]).toEqual({ content: 'ZIP', settings: mapped });
  expect(buttons('核准')).toHaveLength(0);
  await click(buttons('保存候选')[0]!);
  await waitFor(() => expect(buttons('核准')[0]?.disabled).toBe(false));
  expect(save).toHaveBeenCalledWith({ content: 'ZIP', settings: mapped });
  await click(
    [...document.querySelectorAll<HTMLElement>('[role=tab]')].find((item) =>
      item.textContent?.includes('环境映射'),
    )!,
  );
  await click(document.querySelector<HTMLElement>('.sm-ref-selector-trigger-clear')!);
  expect(buttons('核准')[0]?.disabled).toBe(true);
  await click(buttons('核对并试算')[0]!);
  await waitFor(() =>
    expect(preview.mock.calls[2]?.[0]).toEqual({
      id: candidate.id,
      version: 2,
      settings: empty.settings,
    }),
  );
  expect(approve).not.toHaveBeenCalled();
});

it('新建应用随审批切换上线时，核准前明确告知并提交意图', async () => {
  const pending = review();
  pending.plan.directory = { create: true, activate: true, evidence: 'review', changes: [] };
  vi.spyOn(appSolutionApi, 'candidateDetail').mockResolvedValue(pending);
  const approve = vi.spyOn(appSolutionApi, 'approveCandidate').mockResolvedValue(approvedReview());
  await render(
    <CandidateDialog appNumber={app.appNumber} source={{ id: candidate.id }} onClose={vi.fn()} />,
  );
  await waitFor(() => expect(buttons('核准')[0]?.disabled).toBe(false));
  await click(buttons('核准')[0]!);
  expect(document.body.textContent).toContain('核准创建应用并随审批切换上线？');
  expect(approve).not.toHaveBeenCalled();
  await click(buttons('核准').at(-1)!);
  await waitFor(() => expect(document.body.textContent).toContain('已核准，尚未生效'));
  expect(approve).toHaveBeenCalledWith({
    id: candidate.id,
    version: candidate.version,
    reviewId: pending.reviewId,
    createAndActivate: true,
  });
});

it('重新打开已失效候选必须先保存，核准时只使用最新摘要和版本', async () => {
  const stale = review({ candidate: { ...candidate, status: 'APPROVED' }, reviewId: 'old' });
  vi.spyOn(appSolutionApi, 'candidateDetail').mockResolvedValue(stale);
  const save = vi
    .spyOn(appSolutionApi, 'saveCandidate')
    .mockResolvedValue(review({ candidate: { ...candidate, version: 3 }, reviewId: 'fresh' }));
  const approve = vi
    .spyOn(appSolutionApi, 'approveCandidate')
    .mockResolvedValue(
      review({ candidate: { ...candidate, status: 'APPROVED', version: 4 }, approved: true }),
    );
  await render(
    <CandidateDialog appNumber={app.appNumber} source={{ id: candidate.id }} onClose={vi.fn()} />,
  );
  await waitFor(() => expect(document.body.textContent).toContain('核准已失效'));
  expect(buttons('安装并切换')).toHaveLength(0);
  expect(buttons('核准')[0]?.disabled).toBe(true);
  await click(buttons('保存候选')[0]!);
  await waitFor(() => expect(buttons('核准')[0]?.disabled).toBe(false));
  expect(save).toHaveBeenCalledWith({ id: candidate.id, version: 2, settings: stale.settings });
  await click(buttons('核准')[0]!);
  await click(buttons('核准').at(-1)!);
  await waitFor(() => expect(document.body.textContent).toContain('已核准，尚未生效'));
  expect(approve).toHaveBeenCalledWith({ id: candidate.id, version: 3, reviewId: 'fresh' });
});

it('从包保存候选后，重新核对已保存版本须使用候选详情权限', async () => {
  const permissions = appSolutionAccess.permissions;
  client.setQueryData(
    ['current-user-permissions', appSolutionAccess.prefix],
    [permissions.list, permissions.previewCandidate, permissions.saveCandidate],
  );
  vi.spyOn(appSolutionApi, 'previewCandidate').mockResolvedValue(review({ candidate: null }));
  vi.spyOn(appSolutionApi, 'saveCandidate').mockResolvedValue(review());
  const source = { content: 'ZIP', digest: release.digest };
  await render(<CandidateDialog appNumber={app.appNumber} source={source} onClose={vi.fn()} />);
  await waitFor(() => expect(buttons('保存候选')[0]?.disabled).toBe(false));
  expect(buttons('核对并试算')).toHaveLength(1);
  await click(buttons('保存候选')[0]!);
  await waitFor(() => expect(document.body.textContent).toContain('修订 2'));
  expect(buttons('核对并试算')).toHaveLength(0);
});

it('审核候选单独分页，已放弃的记录不能打开，放弃命令需要明确确认', async () => {
  vi.spyOn(domainViews, 'getDomainView').mockReturnValue(
    lazy(async () => ({ default: () => null })),
  );
  const page = { pageNum: 1, pageSize: 20, total: 2 };
  vi.spyOn(appSolutionApi, 'listPage').mockResolvedValue({
    ...page,
    total: 1,
    records: [solution],
  });
  const candidates = vi.spyOn(appSolutionApi, 'candidatePage').mockResolvedValue({
    ...page,
    records: [
      candidate,
      { ...candidate, id: 'different', number: 'old-trip', status: 'DISCARDED' },
    ],
  });
  vi.spyOn(appSolutionApi, 'candidateDetail').mockResolvedValue(review());
  const discard = vi.spyOn(appSolutionApi, 'discardCandidate').mockResolvedValue(true);
  await render(<AppSolutionListPage {...app} />);
  await waitFor(() => expect(host.textContent).toContain('审核候选'));
  await click(
    [...host.querySelectorAll<HTMLElement>('label')].find(
      (item) => item.textContent === '审核候选',
    )!,
  );
  await waitFor(() => expect(host.textContent).toContain('已放弃'));
  expect(candidates).toHaveBeenCalledWith(expect.objectContaining({ pageNum: 1, pageSize: 20 }));
  expect(buttons('old-trip')).toHaveLength(0);
  await click(buttons('trip')[0]!);
  await waitFor(() => expect(buttons('放弃候选')).toHaveLength(1));
  await click(buttons('放弃候选')[0]!);
  expect(discard).not.toHaveBeenCalled();
  await click(buttons('放弃候选').at(-1)!);
  await waitFor(() =>
    expect(discard).toHaveBeenCalledWith({ id: candidate.id, version: candidate.version }),
  );
});

it('调整已核准候选时先确认撤销旧核准，撤去保存权限后不能继续提交', async () => {
  const old = review({
    candidate: { ...candidate, status: 'APPROVED' },
    approved: true,
    references: [
      {
        kind: 'USER',
        number: 'A01',
        locations: ['出差审批'],
        suggestedId: '20',
        suggestedName: '本地审核人',
      },
    ],
  });
  vi.spyOn(appSolutionApi, 'candidateDetail').mockResolvedValue(old);
  const save = vi.spyOn(appSolutionApi, 'saveCandidate').mockResolvedValue(review());
  await render(
    <CandidateDialog appNumber={app.appNumber} source={{ id: candidate.id }} onClose={vi.fn()} />,
  );
  await waitFor(() => expect(buttons('采用')).toHaveLength(1));
  await click(buttons('采用')[0]!);
  expect(buttons('安装并切换')).toHaveLength(0);
  await click(buttons('保存候选')[0]!);
  expect(save).not.toHaveBeenCalled();
  await act(async () => {
    client.setQueryData(
      ['current-user-permissions', appSolutionAccess.prefix],
      [appSolutionAccess.permissions.list, appSolutionAccess.permissions.candidateDetail],
    );
  });
  await waitFor(() => expect(buttons('保存候选')).toHaveLength(0));
  await click(buttons('更新候选').at(-1)!);
  expect(save).not.toHaveBeenCalled();
  await waitFor(() => expect(document.body.textContent).toContain('候选或权限已变化'));
});

const approvedCandidate: Candidate = { ...candidate, status: 'APPROVED' };

function approvedReview() {
  return review({
    approved: true,
    candidate: approvedCandidate,
    plan: {
      ...plan,
      readOnly: true,
      planId: '',
      items: [
        ...plan.items,
        {
          kind: 'FLOW',
          key: 'travelReview',
          name: first.name,
          action: 'CREATE',
          version: 1,
          sourceVersion: 3,
          previousVersion: 0,
          changes: ['自动执行已授权', '启用财务审批', '启用总部审批'],
        },
      ],
    },
    settings: {
      mappings: [],
      routes: [
        {
          flow: 'travelReview',
          name: '总部审批',
          priority: 20,
          scope: 'ALL',
          includeChildren: false,
        },
      ],
      samples: [],
      authorizations: ['travelReview'],
    },
  });
}

async function openCandidateList(...rows: Candidate[]) {
  vi.spyOn(domainViews, 'getDomainView').mockReturnValue(
    lazy(async () => ({ default: () => null })),
  );
  const page = { pageNum: 1, pageSize: 20, total: 1 };
  vi.spyOn(appSolutionApi, 'listPage').mockResolvedValue({ ...page, records: [solution] });
  vi.spyOn(appSolutionApi, 'candidatePage').mockResolvedValue({
    ...page,
    total: rows.length,
    records: rows,
  });
  await render(<AppSolutionListPage {...app} />);
  await waitFor(() => expect(host.textContent).toContain('审核候选'));
  await click(
    [...host.querySelectorAll<HTMLElement>('label')].find(
      (item) => item.textContent === '审核候选',
    )!,
  );
  await waitFor(() => expect(host.textContent).toContain('核准记录'));
  await waitFor(() => expect(buttons('trip')).toHaveLength(1));
  await click(buttons('trip')[0]!);
}

it('已核准候选只按审核摘要、修订和请求号切换，关闭重开仍能重试同一条命令', async () => {
  const approved = approvedReview();
  vi.spyOn(appSolutionApi, 'candidateDetail').mockResolvedValue(approved);
  const install = vi
    .spyOn(appSolutionApi, 'installCandidate')
    .mockRejectedValueOnce(new Error('连接中断'))
    .mockImplementation(async ({ requestId }) => ({
      ...run,
      requestId,
      items: approved.plan.items,
    }));
  vi.spyOn(client, 'invalidateQueries').mockResolvedValue();
  vi.spyOn(client, 'refetchQueries').mockResolvedValue();
  await openCandidateList(approvedCandidate);
  await waitFor(() => expect(buttons('安装并切换')[0]?.disabled).toBe(false));
  await click(buttons('安装并切换')[0]!);
  expect(install).not.toHaveBeenCalled();
  expect(document.body.textContent).toContain('已核准修订 2 · 1 条审批方案（涉及全部组织）');
  expect(document.body.textContent).toContain('在途审批沿用原流程版本');
  expect(document.body.textContent).toContain('涉及 1 个流程的自动执行授权');
  await click(buttons('安装并切换').at(-1)!);
  await waitFor(() => expect(buttons('重试原请求')).toHaveLength(1));
  await click(buttons('取消').at(-1)!);
  const original = install.mock.calls[0]![0];
  expect(original).toEqual({
    id: candidate.id,
    version: candidate.version,
    reviewId: approved.reviewId,
    requestId: expect.any(String),
  });
  expect(buttons('放弃候选')).toHaveLength(0);
  expect(buttons('保存候选')).toHaveLength(0);
  // 权限刷新期间不能使用原授权，权限恢复后也不能丢掉结果未知的安装请求。
  const permissionKey = ['current-user-permissions', appSolutionAccess.prefix];
  await act(async () => {
    client.setQueryData(permissionKey, []);
  });
  await waitFor(() => expect(buttons('重试原请求')).toHaveLength(0));
  expect(document.body.textContent).not.toContain(original.requestId);
  await act(async () => {
    client.setQueryData(permissionKey, ['*']);
  });
  await waitFor(() => expect(buttons('重试原请求')).toHaveLength(1));
  expect(document.body.textContent).toContain(original.requestId);
  await click(buttons('关闭').at(-1)!);
  await click(buttons('trip')[0]!);
  await waitFor(() => expect(document.body.textContent).toContain(original.requestId));
  await click(buttons('重试原请求')[0]!);
  await click(buttons('重试').at(-1)!);
  await waitFor(() => expect(document.body.textContent).toContain('启用总部审批'));
  expect(install).toHaveBeenCalledTimes(2);
  expect(install.mock.calls[1]![0]).toEqual(original);
  expect(buttons('安装并切换')).toHaveLength(0);
  expect(buttons('放弃候选')).toHaveLength(0);
  expect(client.invalidateQueries).toHaveBeenCalledWith({
    queryKey: ['workflow', 'process'],
    refetchType: 'none',
  });
});

it('关闭安装结果后，延迟完成的应用导航不能丢弃另一候选的映射修改', async () => {
  const next = { ...candidate, id: '123', number: 'repair', name: '设备维修' };
  const draft = review({
    candidate: next,
    plan: { ...plan, number: next.number, name: next.name, readOnly: true, planId: '' },
    references: [
      {
        kind: 'USER',
        number: 'A-02',
        locations: ['报修审批 · 审核'],
        suggestedId: '234',
        suggestedName: '维修主管',
      },
    ],
  });
  vi.spyOn(appSolutionApi, 'candidateDetail')
    .mockResolvedValueOnce(approvedReview())
    .mockResolvedValue(draft);
  vi.spyOn(appSolutionApi, 'installCandidate').mockResolvedValue(run);
  vi.spyOn(client, 'invalidateQueries').mockResolvedValue();
  vi.spyOn(client, 'refetchQueries').mockResolvedValue();
  client.setQueryData(appQueryKeys.domainApps(), [
    { appList: [{ domainNumber: 'demo', number: 'office' }] },
  ]);
  let complete!: (result: navigation.OpenAppResult) => void;
  const pending = new Promise<navigation.OpenAppResult>((resolve) => {
    complete = resolve;
  });
  const enter = vi.spyOn(navigation, 'openApp').mockReturnValue(pending);
  showWorkspaceMenu();
  await openCandidateList(approvedCandidate, next);
  await waitFor(() => expect(buttons('安装并切换')[0]?.disabled).toBe(false));
  await click(buttons('安装并切换')[0]!);
  await click(buttons('安装并切换').at(-1)!);
  await waitFor(() => expect(buttons('进入应用')).toHaveLength(1));
  expect(buttons('投用检查')[0]?.disabled).toBe(false);
  await click(buttons('进入应用')[0]!);
  expect(enter).toHaveBeenCalledWith('office');
  await waitFor(() => expect(buttons('投用检查')[0]?.disabled).toBe(true));
  await click(buttons('关闭').at(-1)!);
  await click(buttons('repair')[0]!);
  await waitFor(() => expect(buttons('采用')).toHaveLength(1));
  await click(buttons('采用')[0]!);
  expect(buttons('保存候选')[0]?.disabled).toBe(false);
  await act(async () => complete({ status: 'opened' }));
  expect(buttons('保存候选')[0]?.disabled).toBe(false);
  await click(buttons('关闭').at(-1)!);
  await waitFor(() => expect(buttons('放弃修改')).toHaveLength(1));
});

it('已安装候选按请求号读取实际执行记录，不依赖候选详情或安装权限', async () => {
  const permissions = appSolutionAccess.permissions;
  client.setQueryData(
    ['current-user-permissions', appSolutionAccess.prefix],
    [permissions.list, permissions.candidates, permissions.history],
  );
  const detail = vi.spyOn(appSolutionApi, 'candidateDetail');
  const history = vi.spyOn(appSolutionApi, 'historyPage').mockResolvedValue({
    pageNum: 1,
    pageSize: 20,
    total: 2,
    records: [
      { ...run, requestId: 'other', message: '其他结果' },
      { ...run, items: approvedReview().plan.items },
    ],
  });
  await openCandidateList({ ...approvedCandidate, status: 'INSTALLED', requestId: run.requestId });
  await waitFor(() => expect(document.body.textContent).toContain('启用总部审批'));
  expect(document.body.textContent).not.toContain('其他结果');
  expect(document.body.textContent).toContain('本地 V1');
  expect(history.mock.calls[0]![0].keyword).toBe(run.requestId);
  expect(detail).not.toHaveBeenCalled();
  expect(buttons('保存候选')).toHaveLength(0);
});

it('候选安装已回滚须重新查询候选，核对后重试生成新的请求号', async () => {
  const approved = approvedReview();
  approved.plan.previous = '0.9.0';
  const detail = vi.spyOn(appSolutionApi, 'candidateDetail').mockResolvedValue(approved);
  const install = vi
    .spyOn(appSolutionApi, 'installCandidate')
    .mockResolvedValue({ ...run, status: 'FAILED', message: '审批方案冲突，已回滚' });
  await render(
    <CandidateDialog appNumber={app.appNumber} source={{ id: candidate.id }} onClose={vi.fn()} />,
  );
  await waitFor(() => expect(buttons('升级并切换')[0]?.disabled).toBe(false));
  await click(buttons('升级并切换')[0]!);
  await click(buttons('升级并切换').at(-1)!);
  await waitFor(() => expect(buttons('重新核对候选')).toHaveLength(1));
  expect(document.body.textContent).toContain('审批方案冲突，已回滚');
  expect(buttons('升级并切换')).toHaveLength(0);
  await click(buttons('重新核对候选')[0]!);
  await waitFor(() => expect(buttons('升级并切换')[0]?.disabled).toBe(false));
  expect(detail).toHaveBeenCalledTimes(2);
  await click(buttons('升级并切换')[0]!);
  await click(buttons('升级并切换').at(-1)!);
  await waitFor(() => expect(install).toHaveBeenCalledTimes(2));
  expect(install.mock.calls[1]![0].requestId).not.toBe(install.mock.calls[0]![0].requestId);
});

it.each(['install', 'installCandidate'] as const)(
  '安装确认期间失去 %s 权限不能执行切换',
  async (lost) => {
    vi.spyOn(appSolutionApi, 'candidateDetail').mockResolvedValue(approvedReview());
    const install = vi.spyOn(appSolutionApi, 'installCandidate');
    await render(
      <CandidateDialog appNumber={app.appNumber} source={{ id: candidate.id }} onClose={vi.fn()} />,
    );
    await waitFor(() => expect(buttons('安装并切换')[0]?.disabled).toBe(false));
    await click(buttons('安装并切换')[0]!);
    const permissions = appSolutionAccess.permissions;
    await act(async () => {
      client.setQueryData(
        ['current-user-permissions', appSolutionAccess.prefix],
        Object.values(permissions).filter((permission) => permission !== permissions[lost]),
      );
    });
    await waitFor(() => expect(buttons('安装并切换')).toHaveLength(1));
    await click(buttons('安装并切换').at(-1)!);
    await waitFor(() => expect(document.body.textContent).toContain('安装条件已变化'));
    expect(install).not.toHaveBeenCalled();
  },
);

it('前端插件契约缺失时已核准候选也无法安装', async () => {
  const approved = approvedReview();
  approved.plan.definitions[0]!.plugins = [
    {
      id: 'missing-plugin',
      key: 'missing',
      event: 'save.validate',
      enabled: true,
      bindings: {},
    },
  ];
  vi.spyOn(appSolutionApi, 'candidateDetail').mockResolvedValue(approved);
  await render(
    <CandidateDialog appNumber={app.appNumber} source={{ id: candidate.id }} onClose={vi.fn()} />,
  );
  await waitFor(() => expect(buttons('安装并切换')[0]?.disabled).toBe(true));
  expect(document.body.textContent).toContain('预检仍有问题');
});

it('已安装的同版流程包不再创建审核候选', async () => {
  const approved = approvedReview();
  approved.plan.previous = approved.plan.release;
  vi.mocked(appSolutionApi.plan).mockResolvedValue(approved.plan);
  await render(
    <InstallDialog
      appNumber={app.appNumber}
      open
      canInstall
      onReview={vi.fn()}
      onClose={vi.fn()}
    />,
  );
  await choosePackage();
  expect(document.body.textContent).toContain('相同版本已安装');
  expect(document.body.textContent).toContain('同版不切换审批');
  expect(buttons('环境映射与审核')).toHaveLength(0);
  expect(buttons('安装')).toHaveLength(0);
});
