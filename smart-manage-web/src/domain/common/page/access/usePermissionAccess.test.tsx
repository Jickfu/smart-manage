// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { onlineManager, QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { expect, it, vi } from 'vitest';
import { getCurrentPermissions } from '@/api/user';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { usePermissionAccess } from './usePermissionAccess';

vi.mock('@/api/user', () => ({ getCurrentPermissions: vi.fn() }));
function Access({ prefix }: { prefix?: string }) {
  const access = usePermissionAccess(prefix);
  return (
    <span>
      {access.loading
        ? '读取中'
        : access.can('resource:save')
          ? '允许'
          : access.error
            ? '失败'
            : '未授权'}
    </span>
  );
}

it('离线首查不误报未授权，权限刷新失败不沿用旧授权，没有权限前缀不等待', async () => {
  installJsdomBrowserStubs();
  const online = onlineManager.isOnline();
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const container = document.createElement('div');
  const root = createRoot(container);
  try {
    onlineManager.setOnline(false);
    vi.mocked(getCurrentPermissions)
      .mockResolvedValueOnce(['resource:save'])
      .mockRejectedValueOnce(new Error('权限请求失败'));
    await act(async () =>
      root.render(
        <QueryClientProvider client={client}>
          <Access prefix="resource" />
          <Access />
        </QueryClientProvider>,
      ),
    );
    expect(container.textContent).toBe('读取中未授权');
    expect(getCurrentPermissions).not.toHaveBeenCalled();
    await act(async () => {
      onlineManager.setOnline(true);
      await new Promise((resolve) => setTimeout(resolve, 10));
    });
    expect(container.textContent).toBe('允许未授权');
    await act(async () => {
      await client.invalidateQueries({ queryKey: ['current-user-permissions'] });
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
    expect(container.textContent).toBe('失败未授权');
  } finally {
    await act(async () => root.unmount());
    client.clear();
    onlineManager.setOnline(online);
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  }
});
