// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import {
  QueryClient,
  QueryClientProvider,
  QueryObserver,
  onlineManager,
} from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { useUserStore } from '@/stores/user';
import type { UserInfoVO } from '@/types/api';
import { passwordPolicyQueryKey } from '@/security/usePasswordPolicy';
import { passwordConfigAccess } from './permissions';
import { passwordConfigApi } from './api';
import { passwordConfigQueryKeys } from './queryKeys';
import PasswordConfigPage from './PasswordConfigPage';

const feedback = vi.hoisted(() => ({ success: vi.fn(), fromError: vi.fn(), warning: vi.fn() }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => feedback,
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));
vi.mock('./api', () => ({ passwordConfigApi: { singleton: vi.fn(), save: vi.fn() } }));

const initial = { id: '1', version: 1, minLength: 15, complexityEnabled: false };
let client: QueryClient;
let container: HTMLDivElement;
let root: ReturnType<typeof createRoot>;
const button = (label: string) =>
  [...container.querySelectorAll('button')].find(
    (item) => item.textContent?.replace(/\s/g, '') === label,
  )!;
const renderEditor = async () => {
  await act(async () =>
    root.render(
      <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
        <QueryClientProvider client={client}>
          <PasswordConfigPage
            appNumber="base"
            title="密码策略"
            tabKey="policy"
            componentKey="policy"
            active
          />
        </QueryClientProvider>
      </ConfigProvider>,
    ),
  );
};

beforeEach(() => {
  vi.clearAllMocks();
  installJsdomBrowserStubs();
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  client.setQueryData(['current-user-permissions', passwordConfigAccess.prefix], ['*']);
  client.setQueryData(passwordConfigQueryKeys.singleton, initial);
  useUserStore.getState().setUserInfo({ administrator: true } as UserInfoVO);
  vi.mocked(passwordConfigApi.save).mockResolvedValue('1');
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
});

afterEach(async () => {
  await act(async () => root.unmount());
  container.remove();
  client.clear();
  onlineManager.setOnline(true);
  useUserStore.getState().clearUser();
  vi.restoreAllMocks();
});

it('普通角色即使持有旧授权也不读取管理详情', async () => {
  useUserStore.getState().setUserInfo({ administrator: false } as UserInfoVO);
  await renderEditor();
  expect(container.textContent).toContain('仅管理员可维护密码策略');
  expect(passwordConfigApi.singleton).not.toHaveBeenCalled();
});

it('离线首次打开时阻断空表单保存', async () => {
  client.removeQueries({ queryKey: passwordConfigQueryKeys.singleton });
  onlineManager.setOnline(false);
  await renderEditor();
  expect(button('保存').disabled).toBe(true);
  expect(container.querySelector<HTMLInputElement>('input')!.disabled).toBe(true);
});

it('编辑时固定草稿与版本，不能用后台刷新的版本直接覆盖其他会话的修改', async () => {
  await renderEditor();
  await act(async () =>
    container.querySelector<HTMLButtonElement>('button[role="switch"]')!.click(),
  );
  await act(async () => {
    client.setQueryData(passwordConfigQueryKeys.singleton, {
      ...initial,
      version: 2,
      minLength: 21,
    });
  });
  await vi.waitFor(() => expect(container.textContent).toContain('密码策略已发生变化'));
  vi.mocked(passwordConfigApi.save).mockRejectedValueOnce(new Error('版本冲突'));
  await act(async () => button('保存').click());
  expect(passwordConfigApi.save).toHaveBeenCalledWith({ ...initial, complexityEnabled: true });
});

it('详情回读失败后只允许重试，恢复后使用新版本', async () => {
  await renderEditor();
  vi.mocked(passwordConfigApi.singleton).mockRejectedValueOnce(new Error('暂时不可用'));
  await act(async () => button('保存').click());
  await vi.waitFor(() => expect(button('重试')).toBeTruthy());
  expect(button('保存').disabled).toBe(true);
  const updated = { ...initial, version: 3, minLength: 20 };
  vi.mocked(passwordConfigApi.singleton).mockResolvedValueOnce(updated);
  await act(async () => button('重试').click());
  await vi.waitFor(() => expect(button('保存').disabled).toBe(false));
  vi.mocked(passwordConfigApi.singleton).mockResolvedValueOnce({ ...updated, version: 4 });
  await act(async () => button('保存').click());
  expect(passwordConfigApi.save).toHaveBeenLastCalledWith(updated);
});

it('保存后取消在途的首次公共规则请求，迟到响应不得覆盖新规则', async () => {
  let finishFirst!: (value: number) => void;
  const first = new Promise<number>((resolve) => {
    finishFirst = resolve;
  });
  const fetchRule = vi.fn().mockReturnValueOnce(first).mockResolvedValue(20);
  const observer = new QueryObserver(client, {
    queryKey: passwordPolicyQueryKey,
    queryFn: fetchRule,
  });
  const unsubscribe = observer.subscribe(() => undefined);
  try {
    await renderEditor();
    vi.mocked(passwordConfigApi.singleton).mockResolvedValueOnce({ ...initial, version: 2 });
    await act(async () => button('保存').click());
    finishFirst(15);
    await vi.waitFor(() => expect(client.getQueryData(passwordPolicyQueryKey)).toBe(20));
    expect(fetchRule).toHaveBeenCalledTimes(2);
  } finally {
    unsubscribe();
  }
});
