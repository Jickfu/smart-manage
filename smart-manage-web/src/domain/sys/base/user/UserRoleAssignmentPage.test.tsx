// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import { useWorkbenchStore } from '@/stores/workbench';
import type { OperationConfirmOptions } from '@/domain/common/component/operationConfirmTypes';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import type { RoleSelectVO } from '../role/types';
import { userApi } from './api';
import { userAccess } from './permissions';
import { userQueryKeys } from './queryKeys';
import type { UserRoleAssignmentWorkspaceVO } from './types';
import UserRoleAssignmentPage from './UserRoleAssignmentPage';
import { openUserRoleAssignment } from './openUserRoleAssignment';

const feedback = vi.hoisted(() => ({ warning: vi.fn(), success: vi.fn(), fromError: vi.fn() }));
vi.mock('@/domain/common/registry/componentRegistry', () => ({
  getRegisteredTabTitle: () => '分配角色',
}));
const confirm = vi.hoisted(() =>
  vi.fn(async (options: OperationConfirmOptions) => {
    await options.onConfirm?.();
    return true;
  }),
);
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => feedback,
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => confirm,
}));
vi.mock('@/domain/common/component/RefSelector', () => ({
  default: ({ onChange }: { onChange: (roles: RoleSelectVO[]) => void }) => (
    <button onClick={() => onChange([{ id: 'Y', number: 'Y', name: '新角色' }])}>增加角色</button>
  ),
}));

const key = userQueryKeys.roleAssignmentWorkspace('user');
let root: Root;
let container: HTMLDivElement;
let client: QueryClient;

beforeEach(async () => {
  installJsdomBrowserStubs();
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  client.setQueryData(['current-user-permissions', userAccess.prefix], ['*']);
  client.setQueryData<UserRoleAssignmentWorkspaceVO>(key, {
    id: 'user',
    name: '测试用户',
    username: 'test',
    number: '100',
    defaultRole: { id: 'inherited', number: 'DEFAULT', name: '默认角色' },
    organizations: [
      {
        org: { id: 'A', number: 'A', name: '组织甲' },
        position: '职员',
        isPrimary: true,
        roles: [{ id: 'X', name: '原角色', number: 'X' }],
      },
      {
        org: { id: 'B', number: 'B', name: '组织乙' },
        position: '职员',
        isPrimary: false,
        roles: [],
      },
    ],
  });
  vi.spyOn(userApi, 'saveRoleAssignment').mockResolvedValue('');
  vi.spyOn(userApi, 'roleAssignmentWorkspace').mockRejectedValue(new Error('刷新失败'));
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  await renderPage();
  await act(async () =>
    container.querySelector<HTMLInputElement>('tr[data-row-key="X"] input')!.click(),
  );
});

async function renderPage(context?: Record<string, string>) {
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <UserRoleAssignmentPage
          appNumber="base"
          tabKey="roles"
          componentKey="roles"
          title="角色分配"
          active
          billId="user"
          context={context}
        />
      </QueryClientProvider>,
    ),
  );
}

afterEach(async () => {
  await act(async () => root.unmount());
  useWorkbenchStore.setState({ workspaces: {} });
  container.remove();
  client.clear();
  vi.restoreAllMocks();
  vi.clearAllMocks();
  vi.unstubAllGlobals();
});

function button(label: string) {
  return [...container.querySelectorAll('button')].find(
    (element) => element.textContent?.replace(/\s/g, '') === label,
  )!;
}

async function confirmClick(label: string) {
  await act(async () => {
    const count = confirm.mock.calls.length;
    button(label).click();
    expect(confirm).toHaveBeenCalledTimes(count + 1);
    await confirm.mock.results[count]!.value;
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
}

it('撤销角色成功后重读失败，编辑其他组织时不会重新授予已撤销的角色', async () => {
  await confirmClick('删除');
  await confirmClick('保存');
  expect(userApi.saveRoleAssignment).toHaveBeenCalledWith({
    userId: 'user',
    assignments: [
      { orgId: 'A', expectedRoleIds: ['X'], roleIds: [] },
      { orgId: 'B', expectedRoleIds: [], roleIds: [] },
    ],
  });
  expect(feedback.warning).toHaveBeenCalledWith('操作已成功，但页面数据刷新失败，请手动刷新');
  expect(feedback.success).not.toHaveBeenCalled();
  expect(container.textContent).not.toContain('原角色');
  await act(async () => container.querySelector<HTMLElement>('tr[data-row-key="B"]')!.click());
  await act(async () => button('增加角色').click());
  await confirmClick('保存');
  expect(userApi.saveRoleAssignment).toHaveBeenNthCalledWith(2, {
    userId: 'user',
    assignments: [
      { orgId: 'A', expectedRoleIds: [], roleIds: [] },
      { orgId: 'B', expectedRoleIds: [], roleIds: ['Y'] },
    ],
  });
});

it('显式跳转到同一用户的其他组织时保留草稿和分配目标，确认按组织列出差异', async () => {
  useWorkbenchStore.getState().initWorkspace('base', {
    id: '1',
    number: 'base',
    name: '系统管理',
    domainNumber: 'sys',
    icon: 'app',
    iconColor: '#165dff',
    seq: 1,
    description: '',
  });
  const assignmentTabs = () =>
    useWorkbenchStore
      .getState()
      .workspaces.base!.contentTabs.filter((tab) => tab.billId === 'user');
  openUserRoleAssignment('base', 'user', 'A');
  const initial = assignmentTabs()[0]!.context!;
  await renderPage(initial);
  await act(async () =>
    container.querySelector<HTMLInputElement>('tr[data-row-key="X"] input')!.click(),
  );
  await confirmClick('删除');
  openUserRoleAssignment('base', 'user', 'B');
  expect(assignmentTabs()).toHaveLength(1);
  expect(assignmentTabs()[0]!.context?.revision).not.toBe(initial.revision);
  await renderPage(assignmentTabs()[0]!.context);
  await act(async () => button('增加角色').click());
  openUserRoleAssignment('base', 'user', 'A');
  await renderPage(assignmentTabs()[0]!.context);
  expect(container.textContent).not.toContain('原角色');
  await confirmClick('保存');
  expect(confirm.mock.calls.at(-1)![0].description).toContain('组织甲 新增 0、移除 1');
  expect(confirm.mock.calls.at(-1)![0].description).toContain('组织乙 新增 1、移除 0');
  expect(userApi.saveRoleAssignment).toHaveBeenCalledWith({
    userId: 'user',
    assignments: [
      { orgId: 'A', expectedRoleIds: ['X'], roleIds: [] },
      { orgId: 'B', expectedRoleIds: [], roleIds: ['Y'] },
    ],
  });
});

it('历史任职标注暂不生效，缺失的目标组织不会回退到主职', async () => {
  const entry = client.getQueryData<UserRoleAssignmentWorkspaceVO>(key)!;
  client.setQueryData(key, {
    ...entry,
    organizations: entry.organizations.map((org) => ({ ...org, archived: true, enabled: false })),
  });
  await renderPage({ orgId: 'B', revision: 'archived' });
  expect(container.textContent).toContain('当前授权暂不生效');
  await renderPage({ orgId: 'removed', revision: 'removed' });
  expect(container.textContent).toContain('未包含指定任职');
  expect(container.textContent).not.toContain('原角色');
  expect(button('删除').disabled).toBe(true);
});

it('后台更新不改变编辑基线，冲突后保留草稿，只有确认且刷新成功才接受新任职和授权', async () => {
  await confirmClick('删除');
  const original = client.getQueryData<UserRoleAssignmentWorkspaceVO>(key)!;
  const latest = {
    ...original,
    organizations: [
      { ...original.organizations[0]!, roles: [{ id: 'Z', name: '其他管理员角色', number: 'Z' }] },
      { ...original.organizations[1]!, org: { id: 'C', number: 'C', name: '组织丙' } },
    ],
  };
  await act(async () => {
    client.setQueryData(key, latest);
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  const conflict = new ApiError({ source: 'API', apiCode: 100409, message: '授权已变化' });
  vi.mocked(userApi.saveRoleAssignment).mockRejectedValueOnce(conflict);
  await confirmClick('保存');
  expect(userApi.saveRoleAssignment).toHaveBeenCalledWith({
    userId: 'user',
    assignments: [
      { orgId: 'A', expectedRoleIds: ['X'], roleIds: [] },
      { orgId: 'B', expectedRoleIds: [], roleIds: [] },
    ],
  });
  expect(feedback.fromError).toHaveBeenCalledWith(conflict);
  expect(button('保存').disabled).toBe(true);
  expect(container.textContent).toContain('请刷新核对后重新分配');
  expect(container.textContent).toContain('组织乙');
  expect(container.textContent).not.toContain('其他管理员角色');

  confirm.mockResolvedValueOnce(false);
  await confirmClick('刷新核对');
  expect(confirm).toHaveBeenLastCalledWith(
    expect.objectContaining({ confirmText: '放弃修改并刷新' }),
  );
  expect(userApi.roleAssignmentWorkspace).not.toHaveBeenCalled();
  await confirmClick('刷新核对');
  expect(userApi.roleAssignmentWorkspace).toHaveBeenCalledTimes(1);
  expect(container.textContent).toContain('有未保存修改');
  expect(container.textContent).toContain('请刷新核对后重新分配');
  expect(feedback.success).not.toHaveBeenCalled();

  vi.mocked(userApi.roleAssignmentWorkspace).mockResolvedValue(latest);
  await confirmClick('刷新核对');
  expect(container.textContent).not.toContain('有未保存修改');
  expect(container.textContent).not.toContain('请刷新核对后重新分配');
  expect(container.textContent).toContain('组织丙');
  expect(container.textContent).toContain('其他管理员角色');
  await act(async () => button('增加角色').click());
  await confirmClick('保存');
  expect(userApi.saveRoleAssignment).toHaveBeenNthCalledWith(2, {
    userId: 'user',
    assignments: [
      { orgId: 'A', expectedRoleIds: ['Z'], roleIds: ['Z', 'Y'] },
      { orgId: 'C', expectedRoleIds: [], roleIds: [] },
    ],
  });
});

it('网络中断不认定为授权冲突或保存成功，保留未保存修改', async () => {
  await confirmClick('删除');
  const error = new ApiError({ source: 'NETWORK', message: '连接中断' });
  vi.mocked(userApi.saveRoleAssignment).mockRejectedValueOnce(error);
  confirm.mockImplementationOnce(async (options) => {
    await expect(options.onConfirm?.()).rejects.toBe(error);
    return false;
  });
  await confirmClick('保存');
  expect(feedback.fromError).toHaveBeenCalledWith(error);
  expect(feedback.success).not.toHaveBeenCalled();
  expect(container.textContent).toContain('有未保存修改');
  expect(container.textContent).not.toContain('请刷新核对后重新分配');
  expect(button('保存').disabled).toBe(false);
});

it('角色搜索隐藏已勾选行时清除删除目标', async () => {
  expect(button('删除').disabled).toBe(false);
  const search = container.querySelector<HTMLInputElement>(
    'input[placeholder="搜索角色编码/名称/描述"]',
  )!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
      search,
      '新角色',
    );
    search.dispatchEvent(new Event('input', { bubbles: true }));
  });
  expect(button('删除').disabled).toBe(true);
  expect(button('保存').disabled).toBe(true);
});
