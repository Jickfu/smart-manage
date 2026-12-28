// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { beforeEach, afterEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { VersionAuthorization } from './VersionAuthorization';
import { designKeys } from './queryKeys';
import { managementKeys } from '../management/queryKeys';
import type { Definition } from './types';

const state = vi.hoisted(() => ({ admin: true, publish: true, post: vi.fn() }));
vi.mock('@/api/request', () => ({ default: { post: state.post } }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ fromError: vi.fn(), success: vi.fn(), warning: vi.fn() }),
}));
vi.mock('@/stores/user', () => ({
  selectIsAdministrator: vi.fn(),
  useUserStore: () => state.admin,
}));
vi.mock('@/domain/common/page/access/usePermissionAccess', () => ({
  usePermissionAccess: () => ({
    can: (permission: string) => permission.endsWith(':publish') && state.publish,
  }),
}));
const release: Definition = {
  id: 'released-12',
  code: 'travel',
  name: '出差审批',
  version: 9,
  publishedVersion: 3,
  businessType: 'demo.office.travel',
  model: '{}',
  updateTime: '',
};
let root: Root;
let container: HTMLDivElement;
let client: QueryClient;
beforeEach(() => {
  installJsdomBrowserStubs();
  state.admin = true;
  state.publish = true;
  state.post.mockResolvedValue({ data: { data: null } });
  container = document.createElement('div');
  root = createRoot(container);
  client = new QueryClient();
});
afterEach(() => {
  act(() => root.unmount());
  client.clear();
  vi.clearAllMocks();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});
function render(authorized: boolean | null) {
  act(() =>
    root.render(
      <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
        <QueryClientProvider client={client}>
          <VersionAuthorization
            definitionId="definition-20"
            release={{ ...release, automationAuthorized: authorized }}
          />
        </QueryClientProvider>
      </ConfigProvider>,
    ),
  );
}
it('普通版本没有授权区，受限版本需同时满足管理员身份和发布权限', () => {
  render(null);
  expect(container.textContent).toBe('');
  state.admin = false;
  render(true);
  expect(container.textContent).toContain('已授权');
  expect(container.querySelector('button')).toBeNull();
  state.admin = true;
  state.publish = false;
  render(false);
  expect(container.textContent).toContain('已收回');
  expect(container.querySelector('button')).toBeNull();
});
it.each([true, false])(
  '原授权为 %s 时使用发布记录的版本锁，填写理由后更新并刷新版本列表',
  async (authorized) => {
    const invalidate = vi.spyOn(client, 'invalidateQueries');
    render(authorized);
    const command = container.querySelector('button')!;
    expect(command.textContent).toBe(authorized ? '收回授权' : '恢复授权');
    act(() => command.click());
    const confirm = document.querySelector<HTMLButtonElement>(
      '[role="dialog"] button.ant-btn-primary',
    )!;
    const field = document.querySelector<HTMLTextAreaElement>('[role="dialog"] textarea')!;
    expect(field.maxLength).toBe(500);
    expect(confirm.disabled).toBe(true);
    const input = (text: string) =>
      act(() => {
        Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value')!.set!.call(
          field,
          text,
        );
        field.dispatchEvent(new Event('input', { bubbles: true }));
      });
    input('  ');
    expect(confirm.disabled).toBe(true);
    input('  核对服务权限  ');
    await act(async () => {
      confirm.click();
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
    expect(state.post).toHaveBeenCalledExactlyOnceWith('/workflow/process/design/authorize', {
      id: release.id,
      version: release.version,
      enabled: !authorized,
      reason: '核对服务权限',
    });
    expect(invalidate.mock.calls.map(([filters]) => filters?.queryKey)).toEqual([
      designKeys.versions('definition-20'),
      managementKeys.all,
    ]);
  },
);
