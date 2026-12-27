// @vitest-environment jsdom
import { act } from 'react';
import { ConfigProvider } from 'antd';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import type { OperationConfirmOptions } from '@/domain/common/component/operationConfirmTypes';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { OperationType } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { sysParamApi } from './api';
import { directoryTree } from './parameterDirectory';
import { sysParamAccess } from './permissions';
import { sysParamQueryKeys } from './queryKeys';
import SysParamEditPage from './SysParamEditPage';
import SysParamListPage from './SysParamListPage';
import type { SysParamDetailVO } from './types';

const confirm = vi.hoisted(() =>
  vi.fn(async (options: OperationConfirmOptions) => {
    await options.onConfirm?.();
    return true;
  }),
);
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => confirm,
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ success: vi.fn(), warning: vi.fn(), fromError: vi.fn() }),
}));

const parameter: SysParamDetailVO = {
  id: '12',
  version: 4,
  number: 'SCRIPT_CONSOLE_TIMEOUT_SECONDS',
  name: '脚本超时',
  isSystem: true,
  value: '70',
  integerRule: {
    minimum: 1,
    maximum: 300,
    defaultValue: 30,
    unit: '秒',
    zeroDisables: false,
    blankUsesDefault: true,
  },
};
const path = {
  domainId: '2',
  domainName: '系统',
  appId: '5',
  appName: '系统管理',
  id: '90',
  name: '参数',
};
const pageProps = { active: true, title: '系统参数', appNumber: 'base', tabKey: 'param' };
let container: HTMLDivElement;
let root: Root;
let client: QueryClient;

beforeEach(() => {
  installJsdomBrowserStubs();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  vi.spyOn(sysParamApi, 'directory').mockResolvedValue([path]);
  vi.spyOn(sysParamApi, 'listPage').mockResolvedValue({
    records: [parameter],
    total: 1,
    pageNum: 1,
    pageSize: 20,
  });
  vi.spyOn(sysParamApi, 'detail').mockResolvedValue(parameter);
  vi.spyOn(sysParamApi, 'save').mockResolvedValue(parameter.id);
});

afterEach(async () => {
  await act(async () => root.unmount());
  container.remove();
  client.clear();
  vi.clearAllMocks();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

async function renderPage(permissions: string[], page: 'list' | 'edit' | 'create' = 'edit') {
  client.setQueryData(['current-user-permissions', sysParamAccess.prefix], permissions);
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          {page === 'list' ? (
            <SysParamListPage {...pageProps} componentKey={componentKeys.sysParam} />
          ) : (
            <SysParamEditPage
              {...pageProps}
              componentKey={componentKeys.sysParamEdit}
              billId={page === 'edit' ? parameter.id : undefined}
              operationType={page === 'edit' ? OperationType.EDIT : OperationType.ADDNEW}
            />
          )}
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
}

function button(label: string) {
  return [...container.querySelectorAll('button')].find(
    (item) => item.textContent?.replace(/\s/g, '') === label,
  );
}

it('参数目录只按 ID 分组，保留空应用，选择器树止于应用', () => {
  const rows = [path, { ...path, id: '91' }, { ...path, appId: '6', id: null }];
  const tree = directoryTree(rows, true);
  expect(tree[0]?.children.map((node) => node.children.length)).toEqual([2, 0]);
  expect(directoryTree(rows, false)[0]?.children[0]?.children).toEqual([]);
});

it('单独授予列表权限可查看数据和目录，不提供详情链接', async () => {
  await renderPage([sysParamAccess.permissions.list], 'list');
  expect(sysParamApi.directory).toHaveBeenCalledTimes(1);
  expect(container.textContent).toContain(parameter.number);
  expect(button(parameter.number)).toBeUndefined();
});

it('仅有保存权限时新增成功刷新列表、关闭临时页签，不进入参数详情', async () => {
  const exit = vi.spyOn(useWorkbenchStore.getState(), 'removeContentTab').mockResolvedValue();
  const listKey = sysParamQueryKeys.list({});
  client.setQueryData(listKey, []);
  await renderPage([sysParamAccess.permissions.save], 'create');
  for (const [field, value] of Object.entries({ number: 'CUSTOM', name: '自定义' })) {
    const input = container.querySelector<HTMLInputElement>(`input[id$="_${field}"]`)!;
    await act(async () => {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, value);
      input.dispatchEvent(new Event('input', { bubbles: true }));
    });
  }
  await act(async () => button('保存')!.click());
  expect(sysParamApi.save).toHaveBeenCalledWith(expect.objectContaining({ number: 'CUSTOM' }));
  expect(client.getQueryState(listKey)?.isInvalidated).toBe(true);
  expect(exit).toHaveBeenCalledWith(pageProps.appNumber, pageProps.tabKey);
  expect(sysParamApi.detail).not.toHaveBeenCalled();
});

it('已有参数失去详情权限时，即使有缓存和保存权限也不能继续编辑', async () => {
  client.setQueryData(sysParamQueryKeys.detail(parameter.id), parameter);
  await renderPage([sysParamAccess.permissions.save]);
  expect(button('重试')).toBeDefined();
  expect(container.querySelector('input[role="spinbutton"]')).toBeNull();
  expect(button('保存')).toBeUndefined();
  expect(sysParamApi.detail).not.toHaveBeenCalled();
});

it('刷新后已隐藏的功能不继续作为系统参数查询范围', async () => {
  await renderPage([sysParamAccess.permissions.list], 'list');
  for (const title of [path.domainName, path.appName, path.name]) {
    const node = [...container.querySelectorAll<HTMLElement>('.ant-tree-title')].find(
      (item) => item.textContent === title,
    );
    await act(async () => node!.click());
  }
  expect(sysParamApi.listPage).toHaveBeenLastCalledWith(
    expect.objectContaining({ featureId: path.id }),
  );
  await act(async () => {
    client.setQueryData(sysParamQueryKeys.directory(), [{ ...path, id: null, name: null }]);
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(vi.mocked(sysParamApi.listPage).mock.lastCall![0].featureId).toBeUndefined();
});

it('内置整数按规则显示并确认恢复，点击保存后才提交', async () => {
  await renderPage(['*']);
  expect(sysParamApi.directory).not.toHaveBeenCalled();
  expect(container.textContent).toContain('1～300');
  const input = container.querySelector<HTMLInputElement>('input[role="spinbutton"]')!;
  expect(input.value).toBe('70');
  await act(async () => button('恢复默认值')!.click());
  expect(confirm).toHaveBeenCalledOnce();
  expect(input.value).toBe('30');
  expect(sysParamApi.save).not.toHaveBeenCalled();
  await act(async () => button('保存')!.click());
  expect(sysParamApi.save).toHaveBeenCalledWith(
    expect.objectContaining({ id: '12', version: 4, value: '30' }),
  );
});

it('授权参数编辑的普通用户也只能查看注册策略', async () => {
  vi.mocked(sysParamApi.detail).mockResolvedValue({
    ...parameter,
    number: 'SELF_REGISTRATION_POLICY',
    value: 'ORGANIZATION:12:职员',
    integerRule: undefined,
  });
  await renderPage(['*']);
  expect(container.textContent).toContain('注册策略');
  expect(button('保存')).toBeUndefined();
  expect(button('恢复默认值')).toBeUndefined();
  expect(sysParamApi.directory).not.toHaveBeenCalled();
});

it('自定义参数详情只读时不请求选择目录', async () => {
  vi.mocked(sysParamApi.detail).mockResolvedValue({
    ...parameter,
    number: 'CUSTOM',
    value: '原文',
    isSystem: false,
    integerRule: undefined,
  });
  await renderPage([sysParamAccess.permissions.detail]);
  expect(button('保存')).toBeUndefined();
  expect(container.querySelector('textarea')?.disabled).toBe(true);
  expect(sysParamApi.directory).not.toHaveBeenCalled();
});
