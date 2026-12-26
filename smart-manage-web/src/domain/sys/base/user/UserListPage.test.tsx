// @vitest-environment jsdom
import { act, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { useUserStore } from '@/stores/user';
import { orgApi } from '../org/api';
import { orgQueryKeys } from '../org/queryKeys';
import type { OrgTreeNode } from '../org/types';
import { userApi } from './api';
import { userAccess } from './permissions';
import UserListPage from './UserListPage';
import RefSelector from '@/domain/common/component/RefSelector';
import { useUserRefSelector } from './refSelector/useUserRefSelector';

vi.mock('@/domain/common/fileArtifactApi', () => ({ downloadFileArtifact: vi.fn() }));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));
const warnSelfReset = vi.hoisted(() => vi.fn());
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ success: vi.fn(), fromError: vi.fn(), warning: warnSelfReset }),
}));
vi.mock('./UserImportModal', () => ({ default: () => null }));
// 保留实际的查询、重试、组织树及导出控件，省去与范围无关的用户表格和列设置。
vi.mock('@/domain/common/page/list/ListPage', () => ({
  default: ({
    error,
    onRetry,
    onRefresh,
    toolbarExtra,
    toolbarActions,
    onSelectChange,
    onPageChange,
    treePanel,
  }: {
    error?: Error;
    onRetry: () => void;
    onRefresh: () => void;
    toolbarExtra: ReactNode;
    onSelectChange: (keys: string[]) => void;
    onPageChange: (page: number, size: number) => void;
    toolbarActions: { key?: string; label?: string; disabled?: boolean; onClick?: () => void }[];
    treePanel: ReactNode;
  }) =>
    error ? (
      <button onClick={onRetry}>重试</button>
    ) : (
      <>
        <button onClick={onRefresh}>刷新</button>
        <button onClick={() => onPageChange(2, 20)}>第二页</button>
        {toolbarExtra}
        {toolbarActions
          .filter((action) => action.key === 'temporaryLogin' || action.key === 'resetPassword')
          .map((action) => (
            <button key={action.key} disabled={action.disabled} onClick={action.onClick}>
              {action.label}
            </button>
          ))}
        <button onClick={() => onSelectChange(['first'])}>选择甲</button>
        <button onClick={() => onSelectChange(['second'])}>选择乙</button>
        {treePanel}
      </>
    ),
}));

let root: Root;
let container: HTMLDivElement;
let client: QueryClient;

const administrator = {
  id: '1',
  username: 'administrator',
  name: '管理员',
  avatar: '',
  themeColor: '',
  assignments: [],
  administrator: true,
};
beforeEach(() => {
  useUserStore.getState().setUserInfo(administrator);
  installJsdomBrowserStubs();
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  client.setQueryData(
    ['current-user-permissions', userAccess.prefix],
    [userAccess.permissions.export],
  );
  vi.spyOn(userApi, 'listPage').mockResolvedValue({
    records: [],
    total: 0,
    pageNum: 1,
    pageSize: 20,
  });
  vi.spyOn(userApi, 'export').mockResolvedValue({
    id: 'file',
    originalName: '用户.xlsx',
    expiresAt: '',
  });
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
});

afterEach(async () => {
  await act(async () => root.unmount());
  container.remove();
  client.clear();
  useUserStore.getState().clearUser();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

async function renderList() {
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <UserListPage appNumber="base" tabKey="users" componentKey="users" title="用户" active />
      </QueryClientProvider>,
    ),
  );
}

function button(label: string) {
  return [...document.querySelectorAll('button')].find(
    (element) => element.textContent?.replace(/\s/g, '') === label,
  );
}

async function waitForButton(label: string) {
  await vi.waitFor(async () => {
    await act(async () => new Promise<void>((resolve) => setTimeout(resolve, 0)));
    expect(button(label)).toBeDefined();
  });
}

function company(id: string, name = id): OrgTreeNode {
  return { id, number: id, name, orgType: 'COMPANY', enabled: true, archived: false, children: [] };
}

it.each([
  { includeUnassigned: false, empty: false },
  { includeUnassigned: true, empty: false },
  { includeUnassigned: false, empty: true },
  { includeUnassigned: true, empty: true },
])(
  '用户引用首次加载组织失败可重试，恢复后按用途查询（允许未分配部门=$includeUnassigned，空树=$empty）',
  async ({ includeUnassigned, empty }) => {
    vi.spyOn(orgApi, 'tree')
      .mockRejectedValueOnce(new Error('组织读取失败'))
      .mockResolvedValue(empty ? [] : [company('A', '总部')]);
    function Selector() {
      const config = useUserRefSelector({ multiple: includeUnassigned, includeUnassigned });
      return <RefSelector {...config} trigger={<button>选人</button>} />;
    }
    await act(async () =>
      root.render(
        <QueryClientProvider client={client}>
          <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
            <Selector />
          </ConfigProvider>
        </QueryClientProvider>,
      ),
    );
    await act(async () => button('选人')!.click());
    await waitForButton('重试');
    expect(button('确定')!.disabled).toBe(true);
    expect(userApi.listPage).not.toHaveBeenCalled();
    expect(document.querySelector('[title="未分配部门"]')).toBeNull();
    await act(async () => button('重试')!.click());
    await vi.waitFor(async () => {
      await act(async () => new Promise<void>((resolve) => setTimeout(resolve, 0)));
      expect(button('确定')!.disabled).toBe(false);
    });
    expect(orgApi.tree).toHaveBeenCalledTimes(2);
    const unassigned = document.querySelector<HTMLElement>('[title="未分配部门"]');
    expect(Boolean(unassigned)).toBe(includeUnassigned);
    const unassignedQuery = {
      pageNum: 1,
      pageSize: 20,
      unassigned: true,
      includeDescendants: false,
    };
    if (empty) {
      if (includeUnassigned)
        expect(userApi.listPage).toHaveBeenCalledExactlyOnceWith(unassignedQuery);
      else expect(userApi.listPage).not.toHaveBeenCalled();
      return;
    }
    expect(userApi.listPage).toHaveBeenCalledExactlyOnceWith(
      expect.objectContaining({ orgId: 'A', includeDescendants: true }),
    );
    if (!includeUnassigned) return;
    await act(async () => unassigned!.click());
    expect(userApi.listPage).toHaveBeenLastCalledWith(unassignedQuery);
    const checkbox = document.querySelector<HTMLInputElement>('.sm-list-tree-footer input')!;
    expect(checkbox.disabled).toBe(true);
    expect(checkbox.checked).toBe(false);
    await act(async () => document.querySelector<HTMLElement>('[title="总部"]')!.click());
    expect(checkbox.disabled).toBe(false);
    expect(checkbox.checked).toBe(true);
  },
);

it('等待组织树时刷新不能触发全量查询，树就绪后默认只查询和导出第一个组织', async () => {
  let complete!: (nodes: OrgTreeNode[]) => void;
  vi.spyOn(orgApi, 'tree').mockReturnValue(
    new Promise((resolve) => {
      complete = resolve;
    }),
  );
  await renderList();
  await act(async () => button('刷新')!.click());
  expect(userApi.listPage).not.toHaveBeenCalled();
  expect(button('按导出模板导出')).toBeUndefined();
  const nodes = [company('A'), company('B')];
  await act(async () => complete(nodes));
  await waitForButton('按导出模板导出');
  const scope = { orgId: 'A', includeDescendants: true };
  expect(userApi.listPage).toHaveBeenCalledExactlyOnceWith(expect.objectContaining(scope));
  await act(async () => button('按导出模板导出')!.click());
  expect(vi.mocked(userApi.export).mock.calls[0]?.[0]).toMatchObject(scope);
  vi.mocked(userApi.listPage).mockResolvedValue({
    records: [],
    pageNum: 2,
    pageSize: 20,
    total: 60,
  });
  await act(async () => button('第二页')!.click());
  expect(userApi.listPage).toHaveBeenLastCalledWith(
    expect.objectContaining({ orgId: 'A', pageNum: 2 }),
  );
  await act(async () => container.querySelector<HTMLElement>('[title="B"]')!.click());
  expect(userApi.listPage).toHaveBeenLastCalledWith(
    expect.objectContaining({ orgId: 'B', pageNum: 1 }),
  );
  // 如果当前节点被封存，组织树更新后不能再用不可见的 B 导出。
  await act(async () => {
    client.setQueryData(orgQueryKeys.tree(false), nodes.slice(0, 1));
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  await act(async () => button('按导出模板导出')!.click());
  expect(vi.mocked(userApi.export).mock.calls[1]?.[0]).toMatchObject(scope);
});

it('组织树失败只重试树，空树恢复后只查询和导出未分配部门的用户', async () => {
  vi.spyOn(orgApi, 'tree').mockRejectedValueOnce(new Error('组织读取失败')).mockResolvedValue([]);
  await renderList();
  await waitForButton('重试');
  expect(userApi.listPage).not.toHaveBeenCalled();
  expect(button('按导出模板导出')).toBeUndefined();
  await act(async () => button('重试')!.click());
  await waitForButton('按导出模板导出');
  const scope = { unassigned: true, includeDescendants: false };
  expect(userApi.listPage).toHaveBeenCalledExactlyOnceWith(expect.objectContaining(scope));
  await act(async () => button('按导出模板导出')!.click());
  expect(vi.mocked(userApi.export).mock.calls[0]?.[0]).toMatchObject(scope);
});

it('普通用户即使持有导出权限也不显示管理员入口，历史组织仍能按实际归属筛选', async () => {
  useUserStore.getState().setUserInfo({ ...administrator, administrator: false });
  vi.spyOn(orgApi, 'tree').mockImplementation(async (showArchived) =>
    showArchived
      ? [
          {
            id: 'past',
            number: 'OLD',
            name: '旧公司',
            archived: true,
            enabled: false,
            orgType: 'COMPANY',
            children: [],
          },
        ]
      : [],
  );
  await renderList();
  await vi.waitFor(async () => {
    await act(async () => new Promise((resolve) => setTimeout(resolve, 0)));
    expect(userApi.listPage).toHaveBeenCalledWith(expect.objectContaining({ unassigned: true }));
  });
  expect(button('按导出模板导出')).toBeUndefined();
  expect(button('生成代登录密码')).toBeUndefined();
  const archived = [...container.querySelectorAll('label')].find((label) =>
    label.textContent?.includes('显示封存'),
  );
  await act(async () => archived!.querySelector('input')!.click());
  await vi.waitFor(async () => {
    await act(async () => new Promise((resolve) => setTimeout(resolve, 0)));
    expect(container.textContent).toContain('旧公司（已封存）');
  });
  await act(async () =>
    container.querySelector<HTMLElement>('[title="旧公司（已封存）"]')!.click(),
  );
  expect(userApi.listPage).toHaveBeenLastCalledWith(expect.objectContaining({ orgId: 'past' }));
});

it('本人随机重置改为引导个人设置，不发起重置命令', async () => {
  vi.spyOn(orgApi, 'tree').mockResolvedValue([]);
  useUserStore.getState().setUserInfo({ ...administrator, id: 'first' });
  const reset = vi.spyOn(userApi, 'resetPassword');
  vi.mocked(userApi.listPage).mockResolvedValue({
    records: [
      {
        id: 'first',
        username: 'administrator',
        number: 'first',
        name: '管理员',
        avatar: '',
        enabled: true,
        assignments: [],
      },
    ],
    total: 1,
    pageNum: 1,
    pageSize: 20,
  });
  await renderList();
  await vi.waitFor(async () => {
    await act(async () => button('选择甲')!.click());
    expect(button('重置密码')!.disabled).toBe(false);
  });
  await act(async () => button('重置密码')!.click());
  expect(warnSelfReset).toHaveBeenCalledWith(expect.stringContaining('个人设置'));
  expect(reset).not.toHaveBeenCalled();
});

it('代登录安全状态请求期间不能重入，切换选中行不改变请求目标', async () => {
  vi.spyOn(orgApi, 'tree').mockResolvedValue([]);
  vi.mocked(userApi.listPage).mockResolvedValue({
    records: ['first', 'second'].map((id) => ({
      id,
      username: id,
      number: id,
      name: id,
      avatar: '',
      enabled: true,
      assignments: [],
    })),
    total: 2,
    pageNum: 1,
    pageSize: 20,
  });
  let complete!: (safe: boolean) => void;
  vi.spyOn(userApi, 'temporaryLoginSafe').mockReturnValue(
    new Promise((resolve) => {
      complete = resolve;
    }),
  );
  await renderList();
  await waitForButton('按导出模板导出');
  await vi.waitFor(async () => {
    await act(async () => button('选择甲')!.click());
    expect(button('生成代登录密码')!.disabled).toBe(false);
  });
  await act(async () => button('生成代登录密码')!.click());
  await act(async () => button('选择乙')!.click());
  expect(button('生成代登录密码')!.disabled).toBe(true);
  await act(async () => button('生成代登录密码')!.click());
  expect(userApi.temporaryLoginSafe).toHaveBeenCalledTimes(1);
  await act(async () => complete(true));
  expect(document.body.textContent).toContain('生成“first”的代登录密码');
});
