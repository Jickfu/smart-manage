// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import '@/domain/common/registry/registry.gen';
import { menuQueryKeys } from '@/domain/sys/base/menu/queryKeys';
import { useUserStore } from '@/stores/user';
import { useWorkbenchStore } from '@/stores/workbench';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { appInfo, resetWorkbench } from '@/test/workbenchFixture';
import { billDesignApi } from '../billDesign/api';
import { billDesignAccess } from '../billDesign/permissions';
import { billDesignKeys } from '../billDesign/queryKeys';
import DevelopmentHome from './DevelopmentHome';

vi.mock('../billDesign/api', () => ({ billDesignApi: { list: vi.fn() } }));
vi.mock('@/domain/common/home/QuickLaunchCard', () => ({
  default: ({ appNumber }: { appNumber: string }) => <div>快速发起 {appNumber}</div>,
}));

const permissionsKey = ['current-user-permissions', billDesignAccess.prefix];
const designs = [
  { objectKey: 'demo.office.travel', name: '出差申请', version: 9, publishedVersion: 2 },
  { objectKey: 'demo.office.expense', name: '差旅报销', version: 0, publishedVersion: 0 },
  { objectKey: 'demo.office.leave', name: '请假申请', version: 1, publishedVersion: 1 },
];
let client: QueryClient;
let root: Root;
let host: HTMLDivElement;

beforeEach(() => {
  installJsdomBrowserStubs();
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  resetWorkbench();
  useWorkbenchStore.getState().initWorkspace('development', appInfo('development'));
  useUserStore.getState().setUserInfo({
    id: 'test',
    currentOrgId: 'org',
    username: 'test',
    name: '测试',
    themeColor: '',
    assignments: [],
    administrator: true,
    avatar: '',
  });
  client.setQueryData(permissionsKey, ['*']);
  vi.mocked(billDesignApi.list).mockResolvedValue(designs);
});

afterEach(() => {
  act(() => root.unmount());
  host.remove();
  client.clear();
  resetWorkbench();
  useUserStore.getState().clearUser();
  vi.restoreAllMocks();
  vi.resetAllMocks();
  vi.unstubAllGlobals();
});

async function renderHome(active = true) {
  await act(async () =>
    root.render(
      <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
        <QueryClientProvider client={client}>
          <DevelopmentHome active={active} />
        </QueryClientProvider>
      </ConfigProvider>,
    ),
  );
}

const values = () => Array.from(host.querySelectorAll('strong'), (element) => element.textContent);

it('激活后按是否发布计数，从总数进入开发平台的设计器，图标刷新复用设计列表', async () => {
  client.setQueryData(menuQueryKeys.userByApp('development'), {
    routes: [
      {
        level: 1,
        number: 'bill_design',
        targetType: 'INTERNAL_PAGE',
        component: 'sys/development/bill-design',
      },
    ],
  });
  await renderHome(false);
  expect(billDesignApi.list).not.toHaveBeenCalled();
  await renderHome();
  await vi.waitFor(() => expect(values()).toEqual(['3', '1', '2']));
  expect(billDesignApi.list).toHaveBeenCalledOnce();
  expect(client.getQueryData(billDesignKeys.list())).toEqual(designs);
  await act(async () =>
    host.querySelector<HTMLButtonElement>('button.sm-home-metric-link')!.click(),
  );
  expect(useWorkbenchStore.getState().workspaces.development?.contentTabs).toContainEqual(
    expect.objectContaining({ componentKey: 'sys/development/bill-design', pageType: 'CUSTOM' }),
  );
  vi.mocked(billDesignApi.list).mockResolvedValueOnce([]);
  const refresh = host.querySelector<HTMLButtonElement>('button[aria-label="刷新单据设计概览"]')!;
  expect(refresh.textContent).toBe('');
  await act(async () => refresh.click());
  await vi.waitFor(() => expect(values()).toEqual(['0', '0', '0']));
  expect(billDesignApi.list).toHaveBeenCalledTimes(2);
});

it('缺少设计器菜单时只有数字，不提供跳转', async () => {
  client.setQueryData(billDesignKeys.list(), designs);
  await renderHome();
  expect(values()).toEqual(['3', '1', '2']);
  expect(host.querySelector('button.sm-home-metric-link')).toBeNull();
});

it('缺少列表权限或管理员身份时保留快速发起，不展示缓存数据或请求列表', async () => {
  client.setQueryData(billDesignKeys.list(), designs);
  await client.invalidateQueries({ queryKey: billDesignKeys.list() });
  client.setQueryData(permissionsKey, []);
  await renderHome();
  expect(host.textContent).toBe('快速发起 development');
  act(() => useUserStore.getState().clearUser());
  client.setQueryData(permissionsKey, ['*']);
  await renderHome();
  expect(host.textContent).toBe('快速发起 development');
  expect(billDesignApi.list).not.toHaveBeenCalled();
});

it('初次加载失败不能显示为零，重试成功后恢复统计', async () => {
  vi.mocked(billDesignApi.list).mockRejectedValueOnce(new Error('读取失败'));
  await renderHome();
  await vi.waitFor(() => expect(host.textContent).toContain('加载失败'));
  expect(values()).toEqual([]);
  await act(async () => host.querySelector('button')!.click());
  await vi.waitFor(() => expect(values()).toEqual(['3', '1', '2']));
});
