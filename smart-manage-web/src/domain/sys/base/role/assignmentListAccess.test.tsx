// @vitest-environment jsdom
import { act, type ReactNode } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { orgApi } from '../org/api';
import { userApi } from '../user/api';
import { userAccess } from '../user/permissions';
import UserListPage from '../user/UserListPage';
import { roleApi } from './api';
import { roleAccess } from './permissions';
import RoleListPage from './RoleListPage';

vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ success: vi.fn(), fromError: vi.fn() }),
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
