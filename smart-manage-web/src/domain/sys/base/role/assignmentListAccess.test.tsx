// @vitest-environment jsdom
import { act, type ReactNode } from 'react';
import { ConfigProvider } from 'antd';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { expect, it, vi } from 'vitest';
import { OperationType } from '@/domain/common/page/types';
import { registerPageRegistrationModules } from '@/domain/common/registry/componentRegistry';
import { useWorkbenchStore } from '@/stores/workbench';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { orgApi } from '../org/api';
import { userApi } from '../user/api';
import userPages from '../user/pageRegistration';
import { userAccess } from '../user/permissions';
import { userQueryKeys } from '../user/queryKeys';
import UserEditPage from '../user/UserEditPage';
import UserListPage from '../user/UserListPage';
import { roleApi } from './api';
import rolePages from './pageRegistration';
import { roleAccess } from './permissions';
import { roleQueryKeys } from './queryKeys';
import RoleEditPage from './RoleEditPage';
import RoleListPage from './RoleListPage';

registerPageRegistrationModules([userPages, rolePages]);
vi.mock('@/security/usePasswordPolicy', () => ({
  usePasswordPolicy: () => ({ rule: { required: true } }),
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ success: vi.fn(), warning: vi.fn(), fromError: vi.fn() }),
}));
vi.mock('../user/UserImportModal', () => ({ default: () => null }));
// 只展示真正的详情列，保留列表页构造列和订阅权限变更的逻辑。
vi.mock('@/domain/common/page/list/ListPage', () => ({
  default: ({
    columns,
  }: {
    columns: { title: string; render?: (value: string, row: { id: string }) => ReactNode }[];
  }) => (
    <>
      {columns
        .find(({ title }) => title === '姓名' || title === '编码')
        ?.render?.('核对详情', { id: '12' })}
    </>
  ),
}));

it.each([
  {
    title: '用户',
    Page: UserListPage,
    access: userAccess,
    assignment: userAccess.permissions.assignRoles,
  },
  {
    title: '角色',
    Page: RoleListPage,
    access: roleAccess,
    assignment: roleAccess.permissions.assignPermissions,
  },
])(
  '$title列表仅授予分配权限时保留文本，补授详情权限后才出现链接',
  async ({ Page, access, assignment }) => {
    installJsdomBrowserStubs();
    const page = { records: [], total: 0, pageNum: 1, pageSize: 20 };
    vi.spyOn(userApi, 'listPage').mockResolvedValue(page);
    vi.spyOn(orgApi, 'tree').mockResolvedValue([]);
    vi.spyOn(roleApi, 'listPage').mockResolvedValue(page);
    vi.spyOn(roleApi, 'defaultRole').mockResolvedValue({ role: null, version: 0 });
    const client = new QueryClient({
      defaultOptions: { queries: { retry: false, staleTime: Infinity } },
    });
    const key = ['current-user-permissions', access.prefix];
    const rights = [access.permissions.list, assignment];
    client.setQueryData(key, rights);
    const container = document.createElement('div');
    const root = createRoot(container);
    try {
      await act(async () =>
        root.render(
          <QueryClientProvider client={client}>
            <Page appNumber="base" tabKey="base" componentKey="base" title="列表" active />
          </QueryClientProvider>,
        ),
      );
      expect(container.textContent).toBe('核对详情');
      expect(container.querySelector('button')).toBeNull();
      await act(async () => {
        client.setQueryData(key, [...rights, access.permissions.detail]);
        await new Promise<void>((resolve) => setTimeout(resolve, 0));
      });
      expect(container.querySelector('button')?.textContent).toBe('核对详情');
    } finally {
      await act(async () => root.unmount());
      client.clear();
      vi.restoreAllMocks();
      vi.unstubAllGlobals();
    }
  },
);

it.each([
  {
    title: '用户',
    componentKey: 'sys/base/user/edit',
    Page: UserEditPage,
    access: userAccess,
    list: userQueryKeys.lists(),
  },
  {
    title: '角色',
    componentKey: 'sys/base/role/edit',
    Page: RoleEditPage,
    access: roleAccess,
    list: roleQueryKeys.lists(),
  },
])(
  '$title新增后没有详情权限时关闭已提交的临时页签，仍刷新列表',
  async ({ title, componentKey, Page, access, list }) => {
    installJsdomBrowserStubs();
    vi.spyOn(orgApi, 'options').mockResolvedValue([]);
    const saveUser = vi.spyOn(userApi, 'save').mockResolvedValue('12');
    const saveRole = vi.spyOn(roleApi, 'save').mockResolvedValue('12');
    const client = new QueryClient({
      defaultOptions: { queries: { retry: false, staleTime: Infinity } },
    });
    client.setQueryData(
      ['current-user-permissions', access.prefix],
      [access.permissions.list, access.permissions.save],
    );
    client.setQueryData(list, []);
    const container = document.createElement('div');
    const root = createRoot(container);
    const store = useWorkbenchStore.getState();
    store.initWorkspace('base', {
      id: '31',
      number: 'base',
      name: '系统管理',
      domainNumber: 'sys',
      icon: '',
      iconColor: '',
      seq: 1,
      description: '',
    });
    store.openAddNewTab('base', componentKey);
    const tabKey = useWorkbenchStore.getState().workspaces.base!.activeContentTabKey;
    try {
      await act(async () =>
        root.render(
          <QueryClientProvider client={client}>
            <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
              <Page
                appNumber="base"
                tabKey={tabKey}
                componentKey={componentKey}
                title={title}
                active
                operationType={OperationType.ADDNEW}
              />
            </ConfigProvider>
          </QueryClientProvider>,
        ),
      );
      const fields =
        Page === UserEditPage ? ['name', 'number', 'username', 'password'] : ['name', 'number'];
      await act(async () => {
        for (const field of fields) {
          const input = container.querySelector<HTMLInputElement>(`input[id$="_${field}"]`)!;
          Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
            input,
            crypto.randomUUID(),
          );
          input.dispatchEvent(new Event('input', { bubbles: true }));
        }
      });
      expect(useWorkbenchStore.getState().beforeCloseCallbacks['base:' + tabKey]).toBeDefined();
      const saveButton = [...container.querySelectorAll('button')].find(
        (button) => button.textContent?.replace(/\s/g, '') === '保存',
      );
      await act(async () => saveButton!.click());
      expect(Page === UserEditPage ? saveUser : saveRole).toHaveBeenCalledOnce();
      expect(client.getQueryState(list)?.isInvalidated).toBe(true);
      expect(
        useWorkbenchStore
          .getState()
          .workspaces.base!.contentTabs.some((tab) => tab.componentKey === componentKey),
      ).toBe(false);
      expect(container.querySelector('form')).toBeNull();
    } finally {
      await act(async () => root.unmount());
      store.destroyWorkspace('base');
      client.clear();
      vi.restoreAllMocks();
      vi.unstubAllGlobals();
    }
  },
);
