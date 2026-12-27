// @vitest-environment jsdom
import { act, StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { activeUiConfigQueryKey } from '@/api/uiConfig';
import * as apps from '@/domain/sys/base/app/api';
import * as pins from '@/domain/sys/base/user/appPinApi';
import { closeAppAndRemove, openApp, openInboxCenter } from '@/services/navigationService';
import { useHeaderTabsStore } from '@/stores/headerTabs';
import { useWorkbenchStore } from '@/stores/workbench';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { appInfo, resetWorkbench } from '@/test/workbenchFixture';
import MainLayout from './MainLayout';

const feedback = vi.hoisted(() => ({ fromError: vi.fn(), warning: vi.fn() }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => feedback,
}));
vi.mock('@/pages/home/Home', () => ({ default: () => null }));
vi.mock('@/pages/app/AppsView', () => ({ default: () => null }));
vi.mock('@/domain/sys/message/inbox/InboxCenter', () => ({ default: () => null }));
vi.mock('@/domain/sys/message/inbox/InboxHeaderButton', () => ({ default: () => null }));
vi.mock('./PersonalSettingsModal', () => ({ default: () => null }));
vi.mock('@/pages/workbench/Workbench', () => ({
  default: ({ initialEntryNumber }: { initialEntryNumber?: string }) => (
    <div data-entry={initialEntryNumber ?? ''} />
  ),
}));

let client: QueryClient;
let root: ReturnType<typeof createRoot>;
let container: HTMLDivElement;

beforeEach(() => {
  installJsdomBrowserStubs();
  Object.defineProperty(HTMLElement.prototype, 'scrollIntoView', {
    configurable: true,
    value: vi.fn(),
  });
  resetWorkbench();
  useHeaderTabsStore.setState(useHeaderTabsStore.getInitialState());
  window.history.replaceState(null, '', '/index.html?app=base&entry=user');
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  client.setQueryData(activeUiConfigQueryKey, {});
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  vi.spyOn(pins, 'fetchPinnedApps').mockResolvedValue([]);
  vi.spyOn(apps, 'openByNumber').mockImplementation(async (number) => appInfo(number));
});

afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  container.remove();
  Reflect.deleteProperty(HTMLElement.prototype, 'scrollIntoView');
  window.history.replaceState(null, '', '/');
  vi.restoreAllMocks();
  vi.clearAllMocks();
  vi.unstubAllGlobals();
});

const renderLayout = () =>
  act(async () => {
    root.render(
      <StrictMode>
        <QueryClientProvider client={client}>
          <MainLayout />
        </QueryClientProvider>
      </StrictMode>,
    );
  });

const entry = () => container.querySelector<HTMLElement>('[data-entry]')?.dataset.entry;
const tabAction = (action: string) =>
  container.querySelector<HTMLButtonElement>(`button[aria-label="${action} 应用 base"]`)!;

it('固定偏好迟到时保留用户主动打开的消息中心，下次手动进入应用不重放启动入口', async () => {
  let restore!: (items: pins.PinnedAppVO[]) => void;
  vi.mocked(pins.fetchPinnedApps).mockReturnValueOnce(
    new Promise((resolve) => {
      restore = resolve;
    }),
  );
  let finishStartup!: (app: ReturnType<typeof appInfo>) => void;
  vi.mocked(apps.openByNumber).mockReturnValueOnce(
    new Promise((resolve) => {
      finishStartup = resolve;
    }),
  );
  await renderLayout();
  await act(async () => openInboxCenter());
  await act(async () => restore([{ number: 'builtin:inbox', name: '消息中心', seq: 1 }]));
  await act(async () => finishStartup(appInfo('base')));
  expect(pins.fetchPinnedApps).toHaveBeenCalledTimes(1);
  expect(apps.openByNumber).toHaveBeenCalledTimes(1);
  expect(useHeaderTabsStore.getState().activeKey).toBe('builtin:inbox');
  expect(useHeaderTabsStore.getState().tabs.at(-1)).toMatchObject({ pinned: true, loaded: true });
  expect(useWorkbenchStore.getState().workspaces.base).toBeUndefined();
  await act(async () => {
    await openApp('base');
  });
  expect(entry()).toBe('');
});

it('固定偏好读取失败不影响启动，未等菜单加载就关闭应用后不再重放启动入口', async () => {
  vi.mocked(pins.fetchPinnedApps).mockRejectedValueOnce(new Error('读取失败'));
  await renderLayout();
  expect(entry()).toBe('user');
  await act(async () => {
    await closeAppAndRemove('base');
  });
  await act(async () => {
    await openApp('base');
  });
  expect(entry()).toBe('');
});

it('启动无需等待固定偏好，恢复期间可切换但不能更改未知的固定状态', async () => {
  let restore!: (items: pins.PinnedAppVO[]) => void;
  vi.mocked(pins.fetchPinnedApps).mockReturnValueOnce(
    new Promise((resolve) => {
      restore = resolve;
    }),
  );
  await renderLayout();
  expect(entry()).toBe('user');
  expect(tabAction('关闭').disabled).toBe(true);
  expect(tabAction('固定').disabled).toBe(true);
  await act(async () => {
    await openApp('home');
  });
  await act(async () => restore([{ number: 'base', name: '应用 base', seq: 1 }]));
  expect(useHeaderTabsStore.getState().activeKey).toBe('home');
  expect(tabAction('取消固定').disabled).toBe(false);
  expect(tabAction('关闭')).toBeNull();
  expect(entry()).toBe('');
});

it('启动应用打开失败只反馈一次，手动重试时停留应用首页', async () => {
  vi.mocked(apps.openByNumber).mockRejectedValueOnce(new Error('打开失败'));
  await renderLayout();
  expect(useHeaderTabsStore.getState().activeKey).toBe('apps');
  expect(feedback.fromError).toHaveBeenCalledTimes(1);
  await act(async () => {
    await openApp('base');
  });
  expect(entry()).toBe('');
});

it('键盘操作关闭和固定按钮不激活父页签，页签自身仍支持键盘切换', async () => {
  await renderLayout();
  await act(async () => {
    await openApp('home');
  });
  for (const key of ['Enter', ' ']) {
    for (const action of ['关闭', '固定']) {
      const event = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true });
      await act(async () => {
        tabAction(action).dispatchEvent(event);
      });
      expect(event.defaultPrevented).toBe(false);
      expect(useHeaderTabsStore.getState().activeKey).toBe('home');
    }
  }
  await act(async () => {
    tabAction('关闭')
      .closest('[role=tab]')!
      .dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
  });
  expect(useHeaderTabsStore.getState().activeKey).toBe('base');
});

it('固定请求期间不能关闭应用，失败后可正常关闭', async () => {
  let rejectPin!: (error: Error) => void;
  vi.spyOn(pins, 'pinApp').mockReturnValueOnce(
    new Promise<never>((_resolve, reject) => {
      rejectPin = reject;
    }),
  );
  await renderLayout();
  await act(async () => tabAction('固定').click());
  expect(tabAction('关闭').disabled).toBe(true);
  await act(async () => tabAction('关闭').click());
  expect(useWorkbenchStore.getState().workspaces.base).toBeDefined();
  await act(async () => rejectPin(new Error('固定失败')));
  await act(async () => tabAction('关闭').click());
  expect(useWorkbenchStore.getState().workspaces.base).toBeUndefined();
});
