// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import type { OperationConfirmOptions } from '@/domain/common/component/operationConfirmTypes';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { useUserStore } from '@/stores/user';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { mottoApi } from './api';
import MottoListPage from './MottoListPage';
import { mottoAccess } from './permissions';
import { mottoQueryKeys } from './queryKeys';
import type { MottoVO } from './types';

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
  useOperationFeedback: () => ({ success: vi.fn(), fromError: vi.fn() }),
}));

const motto: MottoVO = { id: '9007199254740993', period: 'MORNING', content: '早啊', version: 3 };
let root: Root;
let container: HTMLDivElement;
let client: QueryClient;

beforeEach(() => {
  installJsdomBrowserStubs();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  client.setQueryData(['current-user-permissions', mottoAccess.prefix], ['*']);
  vi.spyOn(mottoApi, 'periodCounts').mockResolvedValue([{ period: 'MORNING', total: 1 }]);
  vi.spyOn(mottoApi, 'listPage').mockResolvedValue({
    records: [motto],
    total: 1,
    pageNum: 1,
    pageSize: 20,
  });
  vi.spyOn(mottoApi, 'detail').mockResolvedValue(motto);
  vi.spyOn(mottoApi, 'save').mockResolvedValue(motto.id);
  vi.spyOn(mottoApi, 'delete').mockResolvedValue('');
});

afterEach(async () => {
  await act(async () => root.unmount());
  container.remove();
  client.clear();
  useUserStore.getState().clearUser();
  vi.restoreAllMocks();
  vi.clearAllMocks();
  vi.unstubAllGlobals();
});

async function flushQuery() {
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
}

async function renderList(administrator = true) {
  useUserStore.getState().setUserInfo({
    id: '1',
    username: 'administrator',
    administrator,
    name: '测试用户',
    avatar: '',
    assignments: [],
    themeColor: '',
  });
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          <MottoListPage
            active
            title="箴言管理"
            appNumber="base"
            componentKey={componentKeys.motto}
            tabKey="motto"
          />
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
  await flushQuery();
}

function button(label: string) {
  return [...document.querySelectorAll('button')].find(
    (item) => item.textContent?.replace(/\s/g, '') === label,
  )!;
}

async function enterContent(value: string) {
  const input = document.querySelector('textarea')!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value')!.set!.call(
      input,
      value,
    );
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
}

it('账号名和通配权限不能替代真实管理员身份', async () => {
  await renderList(false);
  expect(mottoApi.listPage).not.toHaveBeenCalled();
  expect(mottoApi.periodCounts).not.toHaveBeenCalled();
  expect(container.textContent).toContain('仅管理员可维护箴言');
});

it('按时段展示，删除确认及命令使用同一行的版本', async () => {
  await renderList();
  expect(container.textContent).toContain('上午');
  expect(button('删除').disabled).toBe(true);
  await act(async () =>
    container.querySelector<HTMLInputElement>('tr[data-row-key] input')!.click(),
  );
  await act(async () => {
    button('删除').click();
    await confirm.mock.results[0]!.value;
  });
  expect(confirm.mock.calls[0]![0].description).toContain('上午：早啊');
  expect(vi.mocked(mottoApi.delete).mock.calls[0]?.[0]).toEqual({ id: motto.id, version: 3 });
  expect(mottoApi.listPage).toHaveBeenCalledTimes(2);
  expect(mottoApi.periodCounts).toHaveBeenCalledTimes(2);
});

async function openExistingMotto() {
  await renderList();
  await act(async () => button(motto.content).click());
  await flushQuery();
  expect(document.querySelector('textarea')!.value).toBe(motto.content);
}

it.each([
  ['空白', '   '],
  ['仅含不可见字符的', '\u200B \u200D\uFE0F'],
  ['超长', '字'.repeat(101)],
  ['多行', '早\n啊'],
])('阻止提交%s箴言', async (_caseName, invalid) => {
  await openExistingMotto();
  await enterContent(invalid);
  await act(async () => button('保存').click());
  expect(mottoApi.save).not.toHaveBeenCalled();
});

it('保存时按码点计数并保留编辑时的版本', async () => {
  await openExistingMotto();
  const content = '字'.repeat(97) + '👩\u200D💻';
  await enterContent(' ' + content + ' ');
  client.setQueryData(mottoQueryKeys.detail(motto.id), { ...motto, version: 4 });
  await flushQuery();
  await act(async () => button('保存').click());
  expect(mottoApi.save).toHaveBeenCalledWith({ ...motto, content });
  expect(mottoApi.listPage).toHaveBeenCalledTimes(2);
});

it('保存后的列表刷新尚未返回时，新增弹窗仍可编辑和取消', async () => {
  await openExistingMotto();
  let finishRefresh!: () => void;
  vi.mocked(mottoApi.listPage).mockReturnValueOnce(
    new Promise((resolve) => {
      finishRefresh = () => resolve({ records: [motto], total: 1, pageNum: 1, pageSize: 20 });
    }),
  );
  await enterContent('编辑后的内容');
  await act(async () => button('保存').click());
  await flushQuery();
  expect(mottoApi.listPage).toHaveBeenCalledTimes(2);
  await act(async () => button('新增').click());
  const input = document.querySelector('textarea')!;
  expect(input.value).toBe('');
  expect(input.disabled).toBe(false);
  expect(button('取消').disabled).toBe(false);
  await act(async () => button('取消').click());
  await act(async () => finishRefresh());
});

it('首笔时段统计未返回时删除箴言，重新读取最新数量', async () => {
  vi.mocked(mottoApi.periodCounts)
    .mockReturnValueOnce(new Promise(() => {}))
    .mockResolvedValue([]);
  await renderList();
  await act(async () =>
    container.querySelector<HTMLInputElement>('tr[data-row-key] input')!.click(),
  );
  await act(async () => {
    button('删除').click();
    await confirm.mock.results[0]!.value;
  });
  expect(mottoApi.periodCounts).toHaveBeenCalledTimes(2);
  expect(client.getQueryData(mottoQueryKeys.periodCounts())).toEqual([]);
});
