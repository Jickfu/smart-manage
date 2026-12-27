// @vitest-environment jsdom
import { QueryClient, QueryClientProvider, onlineManager } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { quickLaunchApi, quickLaunchQueryKeys } from '@/domain/sys/base/user/quickLaunchApi';
import QuickLaunchCard from './QuickLaunchCard';

vi.mock('@/stores/user', () => ({ useUserStore: () => true }));
vi.mock('@/services/navigationService', () => ({ openMenuItem: vi.fn() }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ success: vi.fn() }),
}));
const options = ['用户管理', '角色管理'].map((name, index) => ({
  menuId: String(index + 1),
  menuNumber: 'menu' + index,
  name,
  appName: '系统管理',
  appNumber: 'base',
}));
let client: QueryClient;
let root: ReturnType<typeof createRoot>;
let container: HTMLDivElement;
const settle = () =>
  act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
const button = (label: string) =>
  [...document.querySelectorAll<HTMLButtonElement>('.ant-modal-footer button')].find(
    (element) => element.textContent?.replace(/\s/g, '') === label,
  )!;
beforeEach(async () => {
  installJsdomBrowserStubs();
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  container = document.createElement('div');
  root = createRoot(container);
  vi.spyOn(quickLaunchApi, 'list').mockResolvedValue([options[0]!]);
  vi.spyOn(quickLaunchApi, 'configuration').mockResolvedValue({ options, selectedMenuIds: ['1'] });
  vi.spyOn(quickLaunchApi, 'save').mockImplementation(() => new Promise(() => {}));
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          <QuickLaunchCard scope="SYSTEM" />
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
  await settle();
});
afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  onlineManager.setOnline(true);
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});
async function openManager() {
  await act(async () =>
    container.querySelector<HTMLButtonElement>('[title="管理快速发起"]')!.click(),
  );
  await settle();
}
it('断网时配置尚未加载，不能将空列表当作用户选择保存', async () => {
  onlineManager.setOnline(false);
  await openManager();
  expect(button('确定').disabled).toBe(true);
});
it('保存后立即重开，必须等新配置返回才能再次勾选和整体替换', async () => {
  vi.mocked(quickLaunchApi.save).mockResolvedValue({
    code: 0,
    msg: '',
    data: undefined,
    traceId: null,
    feedbackLevel: null,
  });
  await openManager();
  await act(async () =>
    document
      .querySelector<HTMLElement>(
        '.sm-quick-launch-tree .ant-tree-treenode-leaf-last .ant-tree-checkbox',
      )!
      .click(),
  );
  await act(async () => button('确定').click());
  await settle();
  expect(quickLaunchApi.save).toHaveBeenCalledWith({ scope: 'SYSTEM', menuIds: ['1', '2'] });
  let finishLoading!: () => void;
  vi.mocked(quickLaunchApi.configuration).mockImplementationOnce(
    () =>
      new Promise((resolve) => {
        finishLoading = () => resolve({ options, selectedMenuIds: ['1', '2'] });
      }),
  );
  await openManager();
  expect(button('确定').disabled).toBe(true);
  expect(document.querySelector('.sm-quick-launch-tree')).toBeNull();
  await act(async () => finishLoading());
  await settle();
  expect(button('确定').disabled).toBe(false);
  await act(async () => button('确定').click());
  expect(quickLaunchApi.save).toHaveBeenLastCalledWith({ scope: 'SYSTEM', menuIds: ['1', '2'] });
});
it('入口读取被拒绝后撤下旧入口并允许重试', async () => {
  expect(container.textContent).toContain('用户管理');
  vi.mocked(quickLaunchApi.list).mockRejectedValueOnce(
    new ApiError({ source: 'HTTP', httpStatus: 403, message: '拒绝' }),
  );
  await act(async () => {
    await client.invalidateQueries({ queryKey: quickLaunchQueryKeys.all });
  });
  await settle();
  expect(container.textContent).not.toContain('用户管理');
  expect(container.textContent?.replace(/\s/g, '')).toContain('重试');
});
it('搜索后勾选保留隐藏项，保存期间不能退出或继续更改', async () => {
  await openManager();
  const input = document.querySelector<HTMLInputElement>('.sm-quick-launch-search input')!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, '角色');
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
  expect(document.querySelector('.sm-quick-launch-tree')?.textContent).not.toContain('用户管理');
  await act(async () =>
    document
      .querySelector<HTMLElement>(
        '.sm-quick-launch-tree .ant-tree-treenode-leaf-last .ant-tree-checkbox',
      )!
      .click(),
  );
  await act(async () => button('确定').click());
  await settle();
  expect(quickLaunchApi.save).toHaveBeenCalledWith({ scope: 'SYSTEM', menuIds: ['1', '2'] });
  expect(button('取消').disabled).toBe(true);
  expect(input.disabled).toBe(true);
});
