// @vitest-environment jsdom
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { act } from 'react';
import { ConfigProvider } from 'antd';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import RoleEditPage from './RoleEditPage';
import RolePermissionAssignmentPage from './RolePermissionAssignmentPage';
import RoleDataScopeAssignmentPage from './RoleDataScopeAssignmentPage';
import { roleApi } from './api';
import { roleQueryKeys } from './queryKeys';
import { userQueryKeys } from '../user/queryKeys';
import { orgQueryKeys } from '../org/queryKeys';
import { orgApi } from '../org/api';
import type { RoleDataScopeWorkspace } from './types';
import { ApiError } from '@/api/ApiError';

const mocks = vi.hoisted(() => ({
  feedback: { warning: vi.fn(), success: vi.fn(), fromError: vi.fn() },
  confirm: vi.fn(),
  dirty: false,
}));
vi.mock('./api', () => ({
  roleApi: {
    dataScopeWorkspace: vi.fn(),
    assignDataScopes: vi.fn(),
    save: vi.fn(),
    detail: vi.fn(),
    assignPermissions: vi.fn(),
    permissionWorkspace: vi.fn(),
  },
}));
vi.mock('../org/api', () => ({ orgApi: { options: vi.fn() } }));
vi.mock('@/domain/common/page/access/usePermissionAccess', () => ({
  usePermissionAccess: () => ({ can: () => true, loading: false }),
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => mocks.feedback,
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => mocks.confirm,
}));
vi.mock('@/domain/common/page/tab/useBeforeCloseGuard', () => ({
  useBeforeCloseGuard: (_app: string, _tab: string, dirty: boolean) => {
    mocks.dirty = dirty;
  },
}));
let container: HTMLDivElement;
let root: Root;
let queryClient: QueryClient;
let workspace: RoleDataScopeWorkspace;
const workspaceKey = roleQueryKeys.dataScopeWorkspace('role-test');
const organizations = [{ id: 'org-one', number: 'ONE', name: '组织一', namePath: '集团/组织一' }];

beforeEach(() => {
  vi.clearAllMocks();
  installJsdomBrowserStubs();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity }, mutations: { retry: false } },
  });
  workspace = {
    roleId: 'role-test',
    defaultRole: false,
    roleNumber: 'admin',
    roleName: '测试角色',
    version: 3,
    defaultDataScope: 'ALL',
    resources: { purchase: ['SAVE', 'VIEW'], invoice: ['READ'] },
    resourceNames: { purchase: 'purchase', invoice: 'invoice' },
    inactiveResources: [],
    rules: [],
  };
  vi.mocked(orgApi.options).mockResolvedValue(organizations);
  vi.mocked(roleApi.dataScopeWorkspace).mockImplementation(async () => workspace);
  vi.mocked(roleApi.assignDataScopes).mockResolvedValue(4);
  mocks.confirm.mockResolvedValue(false);
  mocks.dirty = false;
});
afterEach(async () => {
  await act(async () => root.unmount());
  queryClient.clear();
  container.remove();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});
async function renderPage() {
  queryClient.setQueryData(workspaceKey, workspace);
  queryClient.setQueryData(orgQueryKeys.options(), organizations);
  await act(async () =>
    root.render(
      <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
        <QueryClientProvider client={queryClient}>
          <RoleDataScopeAssignmentPage
            appNumber="sys"
            componentKey="role-data-scope"
            tabKey="role-test"
            title="数据范围"
            billId="role-test"
            active
          />
        </QueryClientProvider>
      </ConfigProvider>,
    ),
  );
}
function button(label: string, parent: ParentNode = container) {
  const result = [...parent.querySelectorAll<HTMLButtonElement>('button')].find(
    (element) => element.textContent?.replace(/\s/g, '') === label,
  );
  expect(result).toBeTruthy();
  return result!;
}
async function click(element: HTMLElement) {
  await act(async () => element.click());
}
async function confirmCommand(index: number) {
  await act(async () => {
    await mocks.confirm.mock.calls[index]![0].onConfirm();
    // 等待 TanStack Query 在下一个任务中发布命令状态，再检查按钮和草稿。
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
}
function rows() {
  return [...container.querySelectorAll<HTMLTableRowElement>('tbody tr[data-row-key]')];
}
async function select(label: string, optionText: string) {
  const input = container.querySelector<HTMLInputElement>(`input[aria-label="${label}"]`)!;
  expect(input).toBeTruthy();
  await act(async () => {
    input.dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
    input.click();
  });
  const option = [...document.querySelectorAll<HTMLElement>('.ant-select-item-option')].find(
    (element) => element.textContent === optionText,
  );
  expect(option, `找不到选项 ${optionText}`).toBeTruthy();
  await click(option!);
}

// 真实 Select、Table、Modal 的多步交互包含布局计算，为本组保留充分执行时间。
describe('角色数据范围编辑交互', { timeout: 15000 }, () => {
  it('admin 可编辑，恢复原值后 clean，顶部右侧不渲染但关闭保护仍获知 dirty', async () => {
    await renderPage();
    expect(container.querySelector('.sm-assignment-header-context')).toBeNull();
    expect(button('保存').disabled).toBe(true);
    expect(mocks.dirty).toBe(false);
    await select('默认数据范围', '本组织');
    expect(mocks.dirty).toBe(true);
    expect(button('保存').disabled).toBe(false);
    await select('默认数据范围', '全部数据');
    expect(mocks.dirty).toBe(false);
    expect(button('保存').disabled).toBe(true);
  });

  it('资料页更新角色版本后保留范围草稿，提交仍使用原版本', async () => {
    await renderPage();
    await select('默认数据范围', '本组织');
    await act(async () => {
      workspace = { ...workspace, version: 4 };
      queryClient.setQueryData(workspaceKey, workspace);
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
    expect(mocks.dirty).toBe(true);
    expect(container.textContent).toContain('角色已发生变化');
    await click(button('保存'));
    await act(async () => mocks.confirm.mock.calls[0]![0].onConfirm());
    expect(roleApi.assignDataScopes).toHaveBeenCalledWith(
      expect.objectContaining({
        version: 3,
        defaultDataScope: 'ORG',
      }),
    );
    expect(mocks.dirty).toBe(false);
  });

  it('资料刷新先失败时，范围回填完成前仍冻结草稿', async () => {
    await renderPage();
    await select('默认数据范围', '本组织');
    vi.spyOn(queryClient, 'invalidateQueries').mockRejectedValueOnce(new Error('资料刷新失败'));
    let resolveScope!: (next: RoleDataScopeWorkspace) => void;
    vi.mocked(roleApi.dataScopeWorkspace).mockReturnValueOnce(
      new Promise((resolve) => {
        resolveScope = resolve;
      }),
    );
    await click(button('保存'));
    let completion!: Promise<void>;
    await act(async () => {
      completion = mocks.confirm.mock.calls[0]![0].onConfirm();
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
    expect(button('新增').disabled).toBe(true);
    await act(async () => {
      resolveScope({ ...workspace, version: 4, defaultDataScope: 'ORG' });
      await completion;
    });
    expect(button('新增').disabled).toBe(false);
    expect(mocks.dirty).toBe(false);
    expect(mocks.feedback.warning).toHaveBeenCalledOnce();
  });

  it('范围保存后重读失败，使用返回版本继续编辑，默认角色确认说明全员影响', async () => {
    workspace.defaultRole = true;
    await renderPage();
    await select('默认数据范围', '本组织');
    vi.mocked(roleApi.dataScopeWorkspace).mockRejectedValueOnce(new Error('离线'));
    await click(button('保存'));
    expect(mocks.confirm.mock.calls[0]![0].description).toContain('所有有效任职的普通用户');
    await confirmCommand(0);
    expect(mocks.dirty).toBe(false);
    expect(button('保存').disabled).toBe(true);
    expect(queryClient.getQueryData(workspaceKey)).toMatchObject({
      version: 4,
      defaultDataScope: 'ORG',
    });
    await select('默认数据范围', '本人相关');
    await click(button('保存'));
    vi.mocked(roleApi.assignDataScopes).mockRejectedValueOnce(
      new ApiError({ source: 'API', apiCode: 100409, message: '状态变化' }),
    );
    await confirmCommand(1);
    expect(roleApi.assignDataScopes).toHaveBeenLastCalledWith(
      expect.objectContaining({ version: 4, expectedDefaultRole: true }),
    );
    expect(button('保存').disabled).toBe(true);
    expect(mocks.dirty).toBe(true);
    await click(button('刷新核对'));
    workspace = { ...workspace, version: 5 };
    await confirmCommand(2);
    expect(mocks.dirty).toBe(false);
  });

  it('重复草稿有独立稳定身份，编辑后单选与增量多选删除都只影响草稿', async () => {
    await renderPage();
    await click(button('新增'));
    await click(button('新增'));
    await click(button('新增'));
    const keys = rows().map((row) => row.dataset.rowKey);
    expect(new Set(keys).size).toBe(3);
    await select('第1行操作', '保存');
    expect(rows().map((row) => row.dataset.rowKey)).toEqual(keys);
    expect(rows()[0]!.classList.contains('ant-table-row-selected')).toBe(true);
    await click(button('删除'));
    expect(rows().map((row) => row.dataset.rowKey)).toEqual(keys.slice(1));
    for (const row of rows())
      await click(row.querySelector<HTMLInputElement>('input[type="checkbox"]')!);
    await click(button('删除'));
    expect(rows()).toHaveLength(0);
    expect(mocks.dirty).toBe(false);
    expect(roleApi.assignDataScopes).not.toHaveBeenCalled();
  });

  it('未投用资源按名称、编码分列展示，保存其他配置时保留操作授权', async () => {
    const resourceType = 'demo.trip_lab.expense';
    workspace.resources[resourceType] = ['READ'];
    workspace.resourceNames[resourceType] = '差旅报销';
    workspace.inactiveResources = [resourceType];
    workspace.rules = [{ resourceType, action: 'READ', scopeType: 'SELF', orgIds: [] }];
    await renderPage();
    expect(rows()[0]!.textContent).toContain('差旅报销（未启用）');
    expect(rows()[0]!.textContent).toContain(resourceType);
    expect(rows()[0]!.textContent).toContain('读取');
    await select('默认数据范围', '本组织');
    await click(button('保存'));
    await confirmCommand(0);
    expect(roleApi.assignDataScopes).toHaveBeenCalledWith(
      expect.objectContaining({ rules: workspace.rules }),
    );
  });

  it('切换资源清操作并保留组织；保存请求没有本地行标识', async () => {
    workspace.rules = [
      {
        resourceType: 'purchase',
        action: 'SAVE',
        scopeType: 'CUSTOM_ORGS',
        orgIds: ['missing-org', 'org-one'],
      },
    ];
    await renderPage();
    const key = rows()[0]!.dataset.rowKey;
    await select('第1行资源', 'invoice');
    expect(rows()[0]!.dataset.rowKey).toBe(key);
    expect(
      container
        .querySelector<HTMLInputElement>('input[aria-label="第1行操作"]')!
        .closest('.ant-select')!.textContent,
    ).not.toContain('保存');
    await select('第1行数据范围', '本人相关');
    await select('第1行数据范围', '自定义组织');
    expect(
      container.querySelector<HTMLInputElement>('.sm-ref-selector-trigger-input')!.value,
    ).toContain('missing-org');
    mocks.confirm.mockImplementation(
      async ({ onConfirm }: { onConfirm: () => Promise<unknown> }) => {
        await onConfirm();
        return true;
      },
    );
    await click(button('保存'));
    expect(roleApi.assignDataScopes).toHaveBeenCalledWith({
      roleId: 'role-test',
      expectedDefaultRole: false,
      version: 3,
      defaultDataScope: 'ALL',
      rules: [
        {
          resourceType: 'invoice',
          action: undefined,
          scopeType: 'CUSTOM_ORGS',
          orgIds: ['missing-org', 'org-one'],
        },
      ],
    });
  });

  it('重复规则及空自定义组织在确认和 mutation 前阻断', async () => {
    await renderPage();
    await click(button('新增'));
    await click(button('新增'));
    await click(button('保存'));
    expect(mocks.feedback.warning).toHaveBeenCalledWith('同一资源操作只能配置一条数据范围规则');
    expect(mocks.confirm).not.toHaveBeenCalled();
    await click(rows()[1]!.querySelector<HTMLInputElement>('input[type="checkbox"]')!);
    await click(button('删除'));
    await select('第1行数据范围', '自定义组织');
    await click(button('保存'));
    expect(mocks.feedback.warning).toHaveBeenCalledWith('请选择至少一个组织');
    expect(roleApi.assignDataScopes).not.toHaveBeenCalled();
  });

  it('未知已选组织在打开并再次确认选择器后仍保留，候选刷新只更新名称', async () => {
    workspace.rules = [
      { resourceType: 'purchase', scopeType: 'CUSTOM_ORGS', orgIds: ['missing-org', 'org-one'] },
    ];
    await renderPage();
    await click(
      container.querySelector<HTMLButtonElement>('.sm-ref-selector-trigger button:last-child')!,
    );
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, 30));
    });
    expect(document.body.textContent).toContain('未解析组织（missing-org）');
    await click(button('确定', document));
    expect(mocks.dirty).toBe(false);
    expect(
      container.querySelector<HTMLInputElement>('.sm-ref-selector-trigger-input')!.value,
    ).toContain('missing-org');
    await act(async () => {
      queryClient.setQueryData(orgQueryKeys.options(), [
        ...organizations,
        { id: 'missing-org', number: 'TWO', name: '组织二', namePath: '集团/组织二' },
      ]);
      await new Promise((resolve) => setTimeout(resolve, 20));
    });
    expect(
      container.querySelector<HTMLInputElement>('.sm-ref-selector-trigger-input')!.value,
    ).toContain('集团/组织二');
    expect(mocks.dirty).toBe(false);
  });

  it('查询变为阻断错误后隐藏交互，旧保存按钮不能提交，草稿仍保留', async () => {
    await renderPage();
    await select('默认数据范围', '本组织');
    const save = button('保存');
    vi.mocked(roleApi.dataScopeWorkspace).mockRejectedValue(
      new ApiError({ source: 'API', apiCode: 100403, message: '无权访问' }),
    );
    await act(async () => {
      await queryClient.refetchQueries({ queryKey: workspaceKey });
      await new Promise((resolve) => setTimeout(resolve, 20));
    });
    expect(container.querySelector<HTMLElement>('.sm-edit-header')!.hidden).toBe(true);
    await click(save);
    expect(roleApi.assignDataScopes).not.toHaveBeenCalled();
    expect(mocks.dirty).toBe(true);
  });
});

it('权限联选只修改草稿，默认角色显示全员影响，重读失败保留已提交基线', async () => {
  const permissionWorkspace = {
    id: 'role-test',
    number: 'role',
    name: '基础权限',
    defaultRole: true,
    permissionIds: ['user'],
    permissions: [
      ['user', 'sys:base:user:listPage'],
      ['org', 'sys:base:org:listPage'],
      ['parent', 'menu-group'],
    ].map(([id, number]) => ({
      id: id!,
      number: number!,
      name: number!,
      domainId: 'sys',
      domainName: '系统',
      appId: 'base',
      appName: '基础',
    })),
    menuDependencies: [{ permissionId: 'user', groupPermissionId: 'parent' }],
  };
  const queryKey = roleQueryKeys.permissionWorkspace('role-test');
  queryClient.setQueryData(queryKey, permissionWorkspace);
  vi.mocked(roleApi.assignPermissions).mockResolvedValueOnce('');
  vi.mocked(roleApi.permissionWorkspace).mockRejectedValueOnce(new Error('读取失败'));
  await act(async () =>
    root.render(
      <QueryClientProvider client={queryClient}>
        <RolePermissionAssignmentPage
          appNumber="sys"
          billId="role-test"
          active
          componentKey="role-permission"
          tabKey="permission"
          title="权限"
        />
      </QueryClientProvider>,
    ),
  );
  expect(container.textContent).toContain('全局默认角色');
  expect(button('保存').disabled).toBe(true);
  await click(button('联选关联权限'));
  expect(button('保存').disabled).toBe(true);
  await confirmCommand(0);
  expect(roleApi.assignPermissions).not.toHaveBeenCalled();
  expect(container.textContent).not.toContain('联选关联权限');
  await click(button('保存'));
  expect(mocks.confirm.mock.calls[1]![0].description).toContain('所有有效任职的普通用户');
  await confirmCommand(1);
  expect(vi.mocked(roleApi.assignPermissions).mock.calls[0]![0]).toEqual({
    roleId: 'role-test',
    expectedDefaultRole: true,
    expectedPermissionIds: ['user'],
    permissionIds: ['user', 'org', 'parent'],
  });
  expect(queryClient.getQueryData(queryKey)).toMatchObject({
    permissionIds: ['user', 'org', 'parent'],
  });
  expect(button('保存').disabled).toBe(true);
});

it.each([
  ['新增权限已删除', '待分配的权限已不在候选列表中'],
  ['默认继承状态已变化', '角色权限或默认继承状态已变化'],
])('后台重读发现%s后保留草稿、阻止提交并允许刷新核对', async (change, notice) => {
  const original = {
    id: 'role-test',
    name: '待授权角色',
    number: 'role',
    defaultRole: false,
    menuDependencies: [],
    permissionIds: [],
    permissions: ['custom', 'other'].map((id) => ({
      id,
      number: id,
      name: id,
      domainId: 'sys',
      domainName: '系统',
      appId: 'base',
      appName: '基础',
    })),
  };
  const queryKey = roleQueryKeys.permissionWorkspace(original.id);
  queryClient.setQueryData(queryKey, original);
  await act(async () =>
    root.render(
      <QueryClientProvider client={queryClient}>
        <RolePermissionAssignmentPage
          appNumber="sys"
          billId={original.id}
          active
          componentKey="role-permission"
          tabKey="permission"
          title="权限"
        />
      </QueryClientProvider>,
    ),
  );
  await click(container.querySelector<HTMLInputElement>('tr[data-row-key="custom"] input')!);
  expect(button('保存').disabled).toBe(false);
  await click(button('保存'));
  const latest =
    change === '新增权限已删除'
      ? { ...original, permissions: original.permissions.slice(1) }
      : { ...original, defaultRole: true };
  await act(async () => {
    queryClient.setQueryData(queryKey, latest);
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(container.textContent).toContain(notice);
  expect(mocks.dirty).toBe(true);
  expect(button('保存').disabled).toBe(true);
  await confirmCommand(0);
  await click(button('保存'));
  expect(mocks.confirm).toHaveBeenCalledTimes(1);
  expect(roleApi.assignPermissions).not.toHaveBeenCalled();
  vi.mocked(roleApi.permissionWorkspace).mockResolvedValueOnce(latest);
  await click(button('刷新核对'));
  await confirmCommand(1);
  expect(mocks.dirty).toBe(false);
  expect(container.textContent).not.toContain(notice);
  await click(container.querySelector<HTMLInputElement>('tr[data-row-key="other"] input')!);
  expect(button('保存').disabled).toBe(false);
});

it('角色改名后只刷新各用户的角色分配工作台，不影响用户详情', async () => {
  const role = {
    id: 'role-test',
    number: 'role',
    name: '角色原名',
    version: 1,
    permissionIds: [],
    defaultDataScope: 'SELF' as const,
  };
  queryClient.setQueryData(roleQueryKeys.detail(role.id), role);
  const assignments = ['user-one', 'user-two'].map(userQueryKeys.roleAssignmentWorkspace);
  for (const key of assignments) queryClient.setQueryData(key, { defaultRole: role });
  const userDetail = userQueryKeys.detail('user-one');
  queryClient.setQueryData(userDetail, { id: 'user-one' });
  await act(async () =>
    root.render(
      <QueryClientProvider client={queryClient}>
        <RoleEditPage
          appNumber="sys"
          billId={role.id}
          active
          componentKey="role-edit"
          tabKey="edit"
          title="角色"
        />
      </QueryClientProvider>,
    ),
  );
  const name = [...container.querySelectorAll<HTMLInputElement>('input')].find(
    (input) => input.value === role.name,
  )!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
      name,
      '角色新名',
    );
    name.dispatchEvent(new Event('input', { bubbles: true }));
  });
  vi.mocked(roleApi.save).mockResolvedValueOnce(role.id);
  vi.mocked(roleApi.detail).mockResolvedValueOnce({ ...role, name: '角色新名', version: 2 });
  await click(button('保存'));
  expect(roleApi.save).toHaveBeenCalledWith(expect.objectContaining({ name: '角色新名' }));
  for (const key of assignments) expect(queryClient.getQueryState(key)?.isInvalidated).toBe(true);
  expect(queryClient.getQueryState(userDetail)?.isInvalidated).toBe(false);
});

it(
  '角色资料与权限分配使用独立快照，冲突后保留原始基线并可刷新核对',
  { timeout: 15000 },
  async () => {
    const role = {
      id: 'role-test',
      number: 'role',
      name: '原名称',
      version: 2,
      permissionIds: ['old'],
    };
    const key = roleQueryKeys.detail(role.id);
    queryClient.setQueryData(key, role);
    const permissionWorkspace = {
      ...role,
      defaultRole: false,
      menuDependencies: [],
      permissions: ['old', 'new'].map((id) => ({
        id,
        number: id,
        name: id,
        domainId: 'sys',
        domainName: '系统',
        appId: 'base',
        appName: '基础',
      })),
    };
    queryClient.setQueryData(roleQueryKeys.permissionWorkspace(role.id), permissionWorkspace);
    const props = { appNumber: 'sys', billId: role.id, active: true };
    await act(async () =>
      root.render(
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          <QueryClientProvider client={queryClient}>
            <section id="details">
              <RoleEditPage {...props} componentKey="role-edit" tabKey="edit" title="角色" />
            </section>
            <section id="permissions">
              <RolePermissionAssignmentPage
                {...props}
                componentKey="role-permission"
                tabKey="permission"
                title="权限"
              />
            </section>
          </QueryClientProvider>
        </ConfigProvider>,
      ),
    );
    const name = [...container.querySelectorAll<HTMLInputElement>('#details input')].find(
      (input) => input.value === '原名称',
    )!;
    await act(async () => {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
        name,
        '草稿名称',
      );
      name.dispatchEvent(new Event('input', { bubbles: true }));
    });
    const next = container.querySelector<HTMLInputElement>(
      '#permissions tr[data-row-key="new"] input[type="checkbox"]',
    )!;
    await click(next);
    await act(async () => {
      queryClient.setQueryData(key, { ...role, permissionIds: [], version: 3, name: '已更新' });
      queryClient.setQueryData(roleQueryKeys.permissionWorkspace(role.id), {
        ...permissionWorkspace,
        permissionIds: [],
      });
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
    expect(name.value).toBe('草稿名称');
    expect(container.textContent).toContain('角色已发生变化');
    await click(button('保存', container.querySelector('#permissions')!));
    vi.mocked(roleApi.assignPermissions).mockRejectedValueOnce(
      new ApiError({ source: 'API', apiCode: 100409, message: '权限已变化' }),
    );
    await confirmCommand(0);
    expect(vi.mocked(roleApi.assignPermissions).mock.calls[0]![0]).toEqual({
      roleId: role.id,
      expectedDefaultRole: false,
      expectedPermissionIds: ['old'],
      permissionIds: ['old', 'new'],
    });
    expect(next.checked).toBe(true);
    expect(button('保存', container.querySelector('#permissions')!).disabled).toBe(true);
    await click(button('刷新核对'));
    vi.mocked(roleApi.permissionWorkspace).mockRejectedValueOnce(new Error('读取失败'));
    await confirmCommand(1);
    expect(next.checked).toBe(true);
    await click(button('刷新核对'));
    vi.mocked(roleApi.permissionWorkspace).mockResolvedValueOnce({
      ...permissionWorkspace,
      permissionIds: [],
    });
    await confirmCommand(2);
    expect(next.checked).toBe(false);
    expect(name.value).toBe('草稿名称');
    vi.mocked(roleApi.save).mockRejectedValueOnce(new Error('版本冲突'));
    await click(button('保存', container.querySelector('#details')!));
    expect(roleApi.save).toHaveBeenCalledWith(
      expect.objectContaining({ version: 2, name: '草稿名称' }),
    );
  },
);
