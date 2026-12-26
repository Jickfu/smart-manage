// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { activeUiConfigQueryKey } from '@/api/uiConfig';
import * as userApi from '@/api/user';
import { useUserStore } from '@/stores/user';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { mottoApi } from '@/domain/sys/base/motto/api';
import Header from './Header';

vi.mock('./HeaderTabs', () => ({ default: () => null }));
vi.mock('./PersonalSettingsModal', () => ({ default: () => null }));
vi.mock('@/domain/sys/message/inbox/InboxHeaderButton', () => ({ default: () => null }));

let client: QueryClient;
let container: HTMLDivElement;
let root: ReturnType<typeof createRoot>;

const organizations: userApi.CurrentOrganizationVO[] = [
  {
    id: '0',
    name: '研发',
    number: 'RD',
    numberPath: 'HQ/RD',
    namePath: '集团/研发',
    current: true,
  },
  {
    id: '1',
    name: '研发二部',
    number: 'RD2',
    numberPath: 'HQ/RD2',
    namePath: '集团/研发二部',
    current: false,
  },
  {
    id: '2',
    name: '测试',
    number: 'QA',
    numberPath: 'HQ/RD/QA',
    namePath: '集团/研发/测试',
    current: false,
  },
];

beforeEach(async () => {
  installJsdomBrowserStubs();
  useUserStore.getState().setUserInfo({
    id: 'user',
    name: '测试用户',
    username: 'user',
    administrator: false,
    avatar: '',
    themeColor: '',
    currentOrgId: '0',
    assignments: ['集团/研发', '集团/研发二部', '集团/研发/测试'].map((orgNamePath, index) => ({
      id: String(index),
      orgNamePath,
      org: { id: String(index), name: orgNamePath.split('/').at(-1)!, number: String(index) },
      isPrimary: index === 0,
      isOrgLeader: false,
    })),
  });
  client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  client.setQueryData(activeUiConfigQueryKey, {});
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  vi.spyOn(mottoApi, 'current').mockResolvedValue(null);
  vi.spyOn(userApi, 'getCurrentOrganizations').mockResolvedValue(organizations);
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          <Header />
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
});

afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  container.remove();
  useUserStore.getState().clearUser();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

const click = (selector: string) =>
  act(async () => document.querySelector<HTMLElement>(selector)!.click());
const togglePanel = () => click('button[aria-label="打开用户菜单"]');
const displayedMotto = () => document.querySelector('.sm-user-panel-motto')?.textContent;
const defaultMotto = '心有所向，日复一日，必有精进。';

it('仅打开头像时取一句，失败沿用缓存，无可用箴言时显示默认文案', async () => {
  const content = '长句'.repeat(50);
  const current = vi
    .mocked(mottoApi.current)
    .mockRejectedValueOnce(new Error('首次失败'))
    .mockResolvedValueOnce(content)
    .mockRejectedValueOnce(new Error('网络异常'))
    .mockResolvedValueOnce(null);
  expect(current).not.toHaveBeenCalled();
  for (const [index, expected] of [defaultMotto, content, content, defaultMotto].entries()) {
    await togglePanel();
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
    expect(current).toHaveBeenCalledTimes(index + 1);
    expect(displayedMotto()).toBe(expected);
    await togglePanel();
    expect(current).toHaveBeenCalledTimes(index + 1);
  }
});

it('仅有不可见字符时回退默认箴言，弹层宽度样式绑定在内容容器', async () => {
  vi.mocked(mottoApi.current).mockResolvedValueOnce('\u200B \u200E\u2060');
  await togglePanel();
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(displayedMotto()).toBe(defaultMotto);
  expect(
    document.querySelector('.sm-user-panel-popover .sm-user-panel-container .sm-user-panel-motto'),
  ).not.toBeNull();
});

it('关闭面板取消旧请求，迟到的结果不覆盖重新打开的箴言', async () => {
  let finishFirst!: (content: string) => void;
  const current = vi
    .mocked(mottoApi.current)
    .mockReturnValueOnce(
      new Promise((resolve) => {
        finishFirst = resolve;
      }),
    )
    .mockResolvedValueOnce('当前箴言');
  await togglePanel();
  expect(displayedMotto()).toBe(defaultMotto);
  await togglePanel();
  expect(current.mock.calls[0]?.[0]?.aborted).toBe(true);
  await togglePanel();
  await act(async () => {
    finishFirst('已关闭的箴言');
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(displayedMotto()).toBe('当前箴言');
});

const modalButton = (text: string) =>
  [...document.querySelectorAll<HTMLButtonElement>('.sm-organization-modal button')].find(
    (button) => button.textContent?.replace(/\s/g, '') === text,
  )!;

async function openOrganizations() {
  await togglePanel();
  await click('button[aria-label="切换组织"]');
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
}

it('组织搜索和切换树节点清除旧选择，按完整编码路径筛选组织及其下级', async () => {
  const confirm = () => modalButton('确定');
  await openOrganizations();
  expect(confirm().disabled).toBe(false);
  await click('tr[data-row-key="1"]');
  expect(confirm().disabled).toBe(false);
  const search = document.querySelector<HTMLInputElement>('input[placeholder="搜索组织"]')!;
  const enter = (value: string) =>
    act(async () => {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
        search,
        value,
      );
      search.dispatchEvent(new Event('input', { bubbles: true }));
    });
  await enter('测试');
  expect(document.querySelector('tr[data-row-key="1"]')).toBeNull();
  expect(confirm().disabled).toBe(true);
  await enter('qa');
  expect(document.querySelector('tr[data-row-key="2"]')?.textContent).toContain('QA');
  expect(document.querySelector('tr[data-row-key="0"]')).toBeNull();
  await enter('');
  await click('tr[data-row-key="1"]');
  await click('.sm-organization-tree [title="研发（RD）"]');
  expect(confirm().disabled).toBe(true);
  expect(document.querySelector('tr[data-row-key="1"]')).toBeNull();
  expect(document.querySelector('tr[data-row-key="0"]')).not.toBeNull();
  expect(document.querySelector('tr[data-row-key="2"]')).not.toBeNull();
});

it('打开才读本人任职，重新打开剔除已失效组织并区分同名分支', async () => {
  const read = vi.mocked(userApi.getCurrentOrganizations);
  expect(read).not.toHaveBeenCalled();
  await openOrganizations();
  expect(document.querySelector('tr[data-row-key="0"]')).not.toBeNull();
  await act(async () => modalButton('取消').click());
  read.mockResolvedValueOnce([
    organizations[2]!,
    {
      id: '3',
      name: '测试',
      number: 'QC',
      numberPath: 'HQ/RD2/QC',
      namePath: '集团/研发/测试',
      current: false,
    },
  ]);
  await openOrganizations();
  expect(read).toHaveBeenCalledTimes(2);
  expect(document.querySelector('tr[data-row-key="0"]')).toBeNull();
  expect(modalButton('确定').disabled).toBe(true);
  await click('.sm-organization-tree [title="研发（RD2）"]');
  expect(document.querySelector('tr[data-row-key="2"]')).toBeNull();
  expect(document.querySelector('tr[data-row-key="3"]')).not.toBeNull();
});

it('读取失败不沿用旧任职，允许在弹框重试', async () => {
  await openOrganizations();
  await act(async () => modalButton('取消').click());
  vi.mocked(userApi.getCurrentOrganizations).mockRejectedValueOnce(new Error('网络中断'));
  await openOrganizations();
  expect(document.querySelector('tr[data-row-key]')).toBeNull();
  expect(modalButton('确定').disabled).toBe(true);
  await act(async () => modalButton('重试').click());
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(document.querySelector('tr[data-row-key="0"]')).not.toBeNull();
});
