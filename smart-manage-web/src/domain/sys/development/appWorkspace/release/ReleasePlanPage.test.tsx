// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { App, ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import { OperationConfirmProvider } from '@/domain/common/component/OperationConfirmProvider';
import { OperationType, type PageComponentProps } from '@/domain/common/page/types';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { useUserStore } from '@/stores/user';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import * as delivery from '../../delivery/refreshResources';
import { appWorkspaceAccess } from '../permissions';
import { appAccess } from '@/domain/sys/base/app/permissions';
import { menuAccess } from '@/domain/sys/base/menu/permissions';
import { billDesignAccess } from '../../billDesign/permissions';
import { billConversionAccess } from '../../billConversion/permissions';
import { billObjectAccess } from '../../billObject/permissions';
import { releaseApi, releaseKeys } from './api';
import ReleasePlanPage from './ReleasePlanPage';
import type { PlanDetail, ReleaseResource } from './types';

const application = 'demo.office';
const travel: ReleaseResource = {
  kind: 'BILL',
  key: application + '.travel',
  name: '出差申请',
  version: 2,
  changed: true,
  master: false,
  dependencies: [],
  details: ['增加费用类型'],
  tables: { head: 't_demo_travel' },
  entityNames: { head: '单据头' },
};
const checked: PlanDetail = {
  id: '9007199254740993',
  version: 2,
  application,
  mode: 'PUBLISH',
  target: application,
  name: '办公',
  status: 'CHECKED',
  items: [
    {
      kind: 'BILL',
      key: travel.key,
      targetKey: travel.key,
      action: 'PUBLISH',
      tables: travel.tables,
    },
  ],
  issues: [],
  steps: [
    {
      kind: 'BILL',
      key: travel.key,
      name: travel.name,
      previousVersion: 2,
      version: 3,
      details: ['增加费用类型'],
    },
  ],
};
const props: PageComponentProps = {
  appNumber: 'development',
  componentKey: componentKeys.appReleasePlan,
  active: true,
  title: '发布计划',
  tabKey: 'plan',
  operationType: OperationType.EDIT,
  billId: checked.id,
};
const permissions = ['current-user-permissions', appWorkspaceAccess.prefix];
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
  client.setQueryData(permissions, ['*']);
  for (const access of [
    appAccess,
    menuAccess,
    billDesignAccess,
    billConversionAccess,
    billObjectAccess,
  ]) {
    client.setQueryData(['current-user-permissions', access.prefix], ['*']);
  }
  vi.spyOn(releaseApi, 'catalog').mockResolvedValue({ items: [travel], replacements: [] });
  vi.spyOn(releaseApi, 'open').mockResolvedValue(checked);
  vi.spyOn(delivery, 'refreshResources').mockResolvedValue();
});
afterEach(async () => {
  await act(async () => root.unmount());
  host.remove();
  client.clear();
  useUserStore.getState().clearUser();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

async function render(changes: Partial<PageComponentProps> = {}) {
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider
          theme={{ zeroRuntime: true, token: { motion: false } }}
          button={{ autoInsertSpace: false }}
        >
          <App>
            <OperationConfirmProvider>
              <ReleasePlanPage {...props} {...changes} />
            </OperationConfirmProvider>
          </App>
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
}
async function waitFor(assertion: () => void) {
  const deadline = Date.now() + 3500;
  for (;;) {
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, 5));
    });
    try {
      assertion();
      return;
    } catch (error) {
      if (Date.now() >= deadline) throw error;
    }
  }
}
const button = (label: string) =>
  [...document.querySelectorAll('button')]
    .filter((item) => item.textContent?.replaceAll(' ', '') === label)
    .at(-1);
const click = (label: string) => act(async () => button(label)!.click());
async function fill(selector: string, value: string) {
  await act(async () => {
    const input = host.querySelector<HTMLInputElement>(selector)!;
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, value);
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
}

it('新增复制计划联动目标编码，只传业务键和映射，保存前不可预检或执行', async () => {
  const save = vi
    .spyOn(releaseApi, 'save')
    .mockResolvedValue({ ...checked, status: 'DRAFT', mode: 'COPY' });
  await render({
    operationType: OperationType.ADDNEW,
    billId: undefined,
    context: { mode: 'COPY', application, appName: '办公' },
  });
  await waitFor(() =>
    expect(host.querySelector('input[aria-label="出差申请目标编码"]')).not.toBeNull(),
  );
  expect(button('预检')?.disabled).toBe(true);
  expect(button('执行复制')?.disabled).toBe(true);
  await fill('input[id$="_number"]', 'trip');
  await fill('input[id$="_name"]', '差旅');
  const code = 'input[aria-label="出差申请目标编码"]';
  expect(host.querySelector<HTMLInputElement>(code)?.value).toBe('demo.trip.travel');
  expect(
    host.querySelector<HTMLInputElement>('input[aria-label="出差申请单据头目标表名"]')?.value,
  ).toBe('t_demo_trip_travel');
  await fill(code, 'demo.trip.ticket');
  await click('保存');
  await waitFor(() => expect(save).toHaveBeenCalledOnce());
  expect(save.mock.calls[0]?.[0]).toEqual({
    application,
    mode: 'COPY',
    target: 'demo.trip',
    name: '差旅',
    items: [
      {
        kind: 'BILL',
        key: travel.key,
        action: 'COPY',
        targetKey: 'demo.trip.ticket',
        tables: { head: 't_demo_trip_travel' },
      },
    ],
  });
});

it('预检显示版本差异，确认期间计划被换版则拒绝按旧版本执行', async () => {
  vi.mocked(releaseApi.open).mockResolvedValue({
    ...checked,
    version: 1,
    status: 'DRAFT',
    steps: [],
  });
  const check = vi.spyOn(releaseApi, 'check').mockResolvedValue(checked);
  const execute = vi.spyOn(releaseApi, 'execute');
  await render();
  await waitFor(() => expect(button('预检')?.disabled).toBe(false));
  expect(button('执行发布')?.disabled).toBe(true);
  await click('预检');
  await waitFor(() => expect(button('执行发布')?.disabled).toBe(false));
  expect(check.mock.calls[0]?.[0]).toEqual({ id: checked.id, version: 1 });
  expect(host.textContent).toContain('增加费用类型');
  await click('执行发布');
  await waitFor(() => expect(document.body.textContent).toContain('确认执行发布'));
  await act(async () => {
    client.setQueryData(releaseKeys(['1', 'org']).detail(checked.id), {
      ...checked,
      version: 3,
      status: 'DRAFT',
      steps: [],
    });
  });
  await waitFor(() => expect(host.textContent).toContain('草稿'));
  await click('执行发布');
  expect(execute).not.toHaveBeenCalled();
});

it('执行响应丢失时沿用原请求重试，失败回执不可再次执行，重检后可用新请求', async () => {
  const execute = vi
    .spyOn(releaseApi, 'execute')
    .mockRejectedValueOnce(new Error('网络中断'))
    .mockRejectedValueOnce(new ApiError({ source: 'API', apiCode: 100409, message: '请求锁冲突' }))
    .mockResolvedValueOnce({
      ...checked,
      version: 3,
      status: 'FAILED',
      message: '预检后版本已改变',
    })
    .mockResolvedValueOnce({ ...checked, version: 5, status: 'SUCCESS', message: '协同发布成功' });
  vi.spyOn(releaseApi, 'check').mockResolvedValue({ ...checked, version: 4 });
  await render();
  await waitFor(() => expect(button('执行发布')?.disabled).toBe(false));
  await click('执行发布');
  await waitFor(() => expect(document.body.textContent).toContain('确认执行发布'));
  await click('执行发布');
  await waitFor(() => expect(button('重试原请求')?.disabled).toBe(false));
  // 确认框内直接重试遇到锁冲突，不能据此解除第一笔请求的锁定。
  await click('执行发布');
  await waitFor(() => expect(execute).toHaveBeenCalledTimes(2));
  await waitFor(() => expect(button('重试原请求')?.disabled).toBe(false));
  await click('取消');
  await render({ active: false });
  expect(button('重试原请求')?.disabled).toBe(true);
  expect(button('保存')).toBeUndefined();
  await render();
  await click('重试原请求');
  await waitFor(() => expect(button('重试')).toBeDefined());
  await click('重试');
  await waitFor(() => expect(host.textContent).toContain('预检后版本已改变'));
  expect(execute.mock.calls[0]?.[0]).toEqual(execute.mock.calls[1]?.[0]);
  expect(execute.mock.calls[0]?.[0]).toEqual(execute.mock.calls[2]?.[0]);
  expect(button('执行发布')?.disabled).toBe(true);
  expect(delivery.refreshResources).not.toHaveBeenCalled();
  await click('预检');
  await waitFor(() => expect(button('执行发布')?.disabled).toBe(false));
  await click('执行发布');
  await waitFor(() => expect(document.body.textContent).toContain('确认执行发布'));
  await click('执行发布');
  await waitFor(() => expect(host.textContent).toContain('协同发布成功'));
  expect(execute.mock.calls[3]?.[0].version).toBe(4);
  expect(execute.mock.calls[3]?.[0].requestId).not.toBe(execute.mock.calls[0]?.[0].requestId);
  expect(delivery.refreshResources).toHaveBeenCalledOnce();
});

it('工作台执行权限不能替代被选单据的发布权限', async () => {
  client.setQueryData(
    ['current-user-permissions', billDesignAccess.prefix],
    [billDesignAccess.permissions.list, billDesignAccess.permissions.detail],
  );
  await render();
  await waitFor(() => expect(host.textContent).toContain('出差申请'));
  expect(button('预检')?.disabled).toBe(true);
  expect(button('执行发布')?.disabled).toBe(true);
});

it('来源新增实体后须同步表映射并重新保存，不沿用旧预检', async () => {
  const tables = { ...travel.tables, costs: 't_demo_costs' };
  vi.mocked(releaseApi.catalog).mockResolvedValue({
    items: [{ ...travel, tables }],
    replacements: [],
  });
  const save = vi.spyOn(releaseApi, 'save').mockResolvedValue({
    ...checked,
    version: 3,
    status: 'DRAFT',
    items: checked.items.map((item) => ({ ...item, tables })),
  });
  await render();
  await waitFor(() => expect(button('同步实体映射')).toBeDefined());
  expect(button('预检')?.disabled).toBe(true);
  expect(button('执行发布')?.disabled).toBe(true);
  await click('同步实体映射');
  expect(button('同步实体映射')).toBeUndefined();
  expect(button('执行发布')?.disabled).toBe(true);
  await click('保存');
  await waitFor(() => expect(save).toHaveBeenCalledOnce());
  expect(save.mock.calls[0]?.[0].items[0]?.tables).toEqual(tables);
});

it('执行响应丢失后刷新取回成功回执，同步刷新发布资源且不重复执行', async () => {
  const execute = vi.spyOn(releaseApi, 'execute').mockRejectedValueOnce(new Error('网络中断'));
  await render();
  await waitFor(() => expect(button('执行发布')?.disabled).toBe(false));
  await click('执行发布');
  await waitFor(() => expect(document.body.textContent).toContain('确认执行发布'));
  await click('执行发布');
  await waitFor(() => expect(button('重试原请求')?.disabled).toBe(false));
  await click('取消');
  vi.mocked(releaseApi.open).mockResolvedValue({
    ...checked,
    version: 3,
    status: 'SUCCESS',
    message: '发布成功',
  });
  await click('刷新');
  await waitFor(() => expect(host.textContent).toContain('发布成功'));
  expect(execute).toHaveBeenCalledOnce();
  expect(delivery.refreshResources).toHaveBeenCalledExactlyOnceWith(client, [
    { kind: travel.kind, key: travel.key, objectKind: undefined },
  ]);
});

it('原请求应答较晚时只能回显执行结果，不能以失败回执覆盖更新的计划', async () => {
  const key = releaseKeys(['1', 'org']).detail(checked.id);
  const latest = { ...checked, version: 4, message: '按新版资源重新预检通过' };
  const execute = vi.spyOn(releaseApi, 'execute').mockImplementation(async () => {
    client.setQueryData(key, latest);
    return { ...checked, version: 3, status: 'FAILED', message: '旧执行失败' };
  });
  await render();
  await waitFor(() => expect(button('执行发布')?.disabled).toBe(false));
  await click('执行发布');
  await waitFor(() => expect(document.body.textContent).toContain('确认执行发布'));
  await click('执行发布');
  await waitFor(() => expect(host.textContent).toContain(latest.message));
  expect(execute).toHaveBeenCalledOnce();
  expect(client.getQueryData(key)).toEqual(latest);
});

it.each([100403, 100409])(
  '服务端明确拒绝执行时不显示结果未知，也不锁住计划编辑（%s）',
  async (apiCode) => {
    const error = new ApiError({ source: 'API', message: '无法执行该计划', apiCode });
    const execute = vi.spyOn(releaseApi, 'execute').mockRejectedValue(error);
    await render();
    await waitFor(() => expect(button('执行发布')?.disabled).toBe(false));
    await click('执行发布');
    await waitFor(() => expect(document.body.textContent).toContain('确认执行发布'));
    await click('执行发布');
    await waitFor(() => expect(execute).toHaveBeenCalledOnce());
    await click('取消');
    expect(button('重试原请求')).toBeUndefined();
    expect(button('选择资源')).toBeDefined();
  },
);

it('丢失资源读取权限后禁止按缓存版本查看或执行', async () => {
  await render();
  await waitFor(() => expect(button('执行发布')?.disabled).toBe(false));
  await act(async () => {
    client.setQueryData(['current-user-permissions', billDesignAccess.prefix], []);
  });
  await waitFor(() => expect(host.textContent).not.toContain('出差申请'));
  expect(button('执行发布')?.disabled ?? true).toBe(true);
});

it('只有只读权限的计划不展示修改、预检或执行命令', async () => {
  const actions = appWorkspaceAccess.permissions;
  client.setQueryData(permissions, [
    actions.releasePlan,
    actions.catalog,
    actions.report,
    actions.reportCatalog,
    actions.printTemplates,
    actions.homeLayout,
    actions.menus,
  ]);
  await render({ operationType: OperationType.VIEW });
  await waitFor(() => expect(host.textContent).toContain('出差申请'));
  for (const label of ['保存', '预检', '执行发布', '选择资源'])
    expect(button(label)).toBeUndefined();
});
