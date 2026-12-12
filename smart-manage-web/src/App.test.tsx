// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { expect, it, vi } from 'vitest';
import { getCurrentSession } from '@/api/user';
import { useUserStore } from '@/stores/user';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import type { UserInfoVO } from '@/types/api';
import App from './App';

vi.mock('@/api/user', () => ({ getCurrentSession: vi.fn() }));
vi.mock('@/router', () => ({ default: [{ path: '/', Component: () => null }] }));
vi.mock('@/domain/common/registry/registry.gen', () => ({}));
vi.mock('@/layouts/AuthenticatedWatermark', () => ({
  AuthenticatedWatermark: ({ children }: { children: React.ReactNode }) => children,
}));

it('刷新恢复会话后，个人设置仍能取得原有性别和生日用于头像或姓名更新', async () => {
  installJsdomBrowserStubs();
  const user: UserInfoVO = {
    id: '123',
    username: 'tester',
    name: '测试用户',
    administrator: false,
    avatar: '',
    themeColor: '#1677ff',
    gender: 'FEMALE',
    birthday: '1992-02-29',
    assignments: [],
  };
  vi.mocked(getCurrentSession).mockResolvedValue({
    code: 0,
    msg: '',
    traceId: null,
    feedbackLevel: null,
    data: { user, csrfToken: 'test' },
  });
  const container = document.createElement('div');
  document.body.append(container);
  const root = createRoot(container);
  try {
    await act(async () => root.render(<App />));
    expect(useUserStore.getState().userInfo).toMatchObject(user);
  } finally {
    await act(async () => root.unmount());
    useUserStore.getState().clearUser();
    container.remove();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  }
});
