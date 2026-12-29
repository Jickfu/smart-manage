// @vitest-environment jsdom
import { act, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { App, ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import request from '@/api/request';
import { OperationConfirmProvider } from '@/domain/common/component/OperationConfirmProvider';
import * as fileDownload from '@/domain/common/dataExchange/fileDownload';
import { OperationType } from '@/domain/common/page/types';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { useUserStore } from '@/stores/user';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { menuQueryKeys } from '@/domain/sys/base/menu/queryKeys';
import { permissionQueryKeys } from '@/domain/sys/base/permission/queryKeys';
import { roleQueryKeys } from '@/domain/sys/base/role/queryKeys';
import { quickLaunchQueryKeys } from '@/domain/sys/base/user/quickLaunchApi';
import { billDesignAccess } from '../billDesign/permissions';
import { billDesignKeys } from '../billDesign/queryKeys';
import { newDefinition } from '../billDesign/model';
import { appSolutionApi } from './api';
import AppSolutionEditPage from './AppSolutionEditPage';
import AppSolutionListPage from './AppSolutionListPage';
import { InstallDialog } from './InstallDialog';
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
  id: '9007199254740993',
  version: 6,
  latest: release.release,
  updateTime: release.createTime,
  bills: [travel.key, expense.key],
  rules: [rule.key],
  releases: [release],
};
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
  for (const access of [appSolutionAccess, billDesignAccess])
    client.setQueryData(['current-user-permissions', access.prefix], ['*']);
  client.setQueryData(appSolutionKeys.catalog(), { bills: [travel, expense], rules: [rule] });
  client.setQueryData(appSolutionKeys.detail(solution.id), solution);
  client.setQueryData(billDesignKeys.catalog(), {
    apps: [{ domain: 'demo', app: 'office', name: '办公样板' }],
    plugins: [],
  });
  plan = {
    ...info,
    ...release,
    planId: 'plan',
    lineage: 'trip-lineage',
    description: '首次发布差旅单据',
    issues: [],
    items: run.items,
    definitions: [newDefinition('demo.office', 'travel', '出差申请', 't_demo_travel')],
  };
  vi.spyOn(appSolutionApi, 'plan').mockResolvedValue(plan);
});
afterEach(async () => {
  await act(async () => root.unmount());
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

async function choosePackage() {
  const input = document.querySelector<HTMLInputElement>('input[type="file"]')!;
  Object.defineProperty(input, 'files', {
    configurable: true,
    value: [new File(['zip'], 'trip.zip', { type: 'application/zip' })],
  });
  await act(async () => {
    input.dispatchEvent(new Event('change', { bubbles: true }));
  });
  await waitFor(() => expect(document.body.textContent).toContain('创建表 t_demo_travel'));
}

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
  await render(<InstallDialog open canInstall onClose={vi.fn()} />);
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

it('安装失败只刷新执行记录，核对同版也应同步菜单、快速发起、权限与角色授权', async () => {
  const history = appSolutionKeys.view('history');
  const related = [
    menuQueryKeys.userByApp('office'),
    quickLaunchQueryKeys.configuration({ scope: 'APPLICATION', appNumber: 'office' }),
    permissionQueryKeys.list({ pageNum: 1 }),
    roleQueryKeys.permissionWorkspace('manager'),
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
  await render(<InstallDialog open canInstall onClose={vi.fn()} />);
  await choosePackage();
  await click(buttons('安装')[0]!);
  await click(buttons('安装').at(-1)!);
  await waitFor(() => expect(document.body.textContent).toContain('方案已回滚'));
  expect(document.body.textContent).toContain('安装失败，执行记录刷新失败');
  expect(document.body.textContent).not.toContain('操作已成功');
  expect(buttons('重新预检')).toHaveLength(1);
});

it('安装确认框打开后撤权，保留的回调不能执行原命令', async () => {
  const install = vi.spyOn(appSolutionApi, 'install');
  await render(<InstallDialog open canInstall onClose={vi.fn()} />);
  await choosePackage();
  await click(buttons('安装')[0]!);
  await render(<InstallDialog open canInstall={false} onClose={vi.fn()} />);
  await click(buttons('安装').at(-1)!);
  await waitFor(() => expect(document.body.textContent).toContain('安装条件已变化'));
  expect(install).not.toHaveBeenCalled();
});

it('更高版本沿用全部成员时仍须确认切换方案版本', async () => {
  plan.previous = '0.9.0';
  plan.items = plan.items.map((item) => ({ ...item, action: 'KEEP', previousVersion: 1 }));
  await render(<InstallDialog open canInstall onClose={vi.fn()} />);
  await choosePackage();
  await click(buttons('升级')[0]!);
  expect(document.body.textContent).toContain('沿用现有资源并升级方案版本');
});

it('未收到安装响应后重试保留整个请求，成功后不允许重复执行', async () => {
  const install = vi
    .spyOn(appSolutionApi, 'install')
    .mockRejectedValueOnce(new Error())
    .mockResolvedValueOnce(run);
  vi.spyOn(client, 'invalidateQueries').mockResolvedValue();
  vi.spyOn(client, 'refetchQueries').mockResolvedValue();
  const dialog = (open: boolean) => <InstallDialog open={open} canInstall onClose={vi.fn()} />;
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
  await waitFor(() => expect(document.body.textContent).toContain('完成安装'));
  expect(install).toHaveBeenCalledTimes(2);
  expect(install.mock.calls[1]![0]).toEqual(initial);
  expect(buttons('安装')).toHaveLength(0);
  expect(client.invalidateQueries).toHaveBeenCalledWith({
    queryKey: billDesignKeys.all,
    refetchType: 'none',
  });
});
