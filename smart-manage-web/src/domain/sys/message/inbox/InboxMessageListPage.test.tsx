// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { renderToStaticMarkup } from 'react-dom/server';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { useUserStore } from '@/stores/user';
import { useWorkbenchStore } from '@/stores/workbench';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { OperationType } from '@/domain/common/page/types';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { inboxBroadcastAccess } from './permissions';
import { useBroadcastDraft } from './broadcastDraft';
import InboxMessageListPage from './InboxMessageListPage';

const actions = vi.hoisted(() => ({
  publish: vi.fn(),
  retry: vi.fn(),
  listPage: vi.fn(),
  detail: vi.fn(),
  confirm: vi.fn(),
  warning: vi.fn(),
  success: vi.fn(),
  fromError: vi.fn(),
}));
vi.mock('./api', () => ({ inboxAdminApi: actions }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => actions,
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => actions.confirm,
}));

const record = {
  title: '中秋节放假通知',
  content: '正文第一行\n第二行',
  id: '312',
  version: 4,
  status: 'DRAFT',
  drafterName: '代拟人员',
  level: 'IMPORTANT',
  expireTime: '2099-09-17 12:00:00',
};
const permissions = ['current-user-permissions', inboxBroadcastAccess.prefix];
let client: QueryClient;
let container: HTMLDivElement;
let root: Root;

beforeEach(() => {
  vi.useFakeTimers();
  installJsdomBrowserStubs();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  client.setQueryData(permissions, ['*']);
  useUserStore.setState({
    userInfo: {
      administrator: true,
      id: '1',
      username: 'admin',
      name: '管理员',
      avatar: '',
      themeColor: '',
      assignments: [],
    },
  });
  actions.listPage.mockResolvedValue({ records: [record], total: 1 });
  actions.detail.mockResolvedValue(record);
});
afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  container.remove();
  useUserStore.setState(useUserStore.getInitialState(), true);
  useWorkbenchStore.setState(useWorkbenchStore.getInitialState(), true);
  vi.restoreAllMocks();
  vi.resetAllMocks();
  vi.unstubAllGlobals();
  vi.useRealTimers();
});

async function update(action: () => void) {
  await act(async () => action());
  await act(async () => vi.advanceTimersByTimeAsync(40));
}
function Editor({ dirty }: { dirty: boolean }) {
  useBroadcastDraft(record.id, dirty);
  return null;
}
async function render(context?: Record<string, string>, dirty = false) {
  await update(() =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          <Editor dirty={dirty} />
          <InboxMessageListPage
            appNumber="message"
            componentKey={componentKeys.inboxBroadcast}
            tabKey="list"
            title="消息发布"
            active
            context={context}
          />
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
}
function button(label: string) {
  return [...container.querySelectorAll('button')].find(
    (element) => element.textContent?.replace(/\s/g, '') === label,
  );
}
function selectRow() {
  container
    .querySelector<HTMLInputElement>('tbody tr.ant-table-row input[type="checkbox"]')!
    .click();
}

it('仅查询不提供标题链接，独立授予详情时只读，二次首页定位覆盖旧筛选及选择', async () => {
  const openBillTab = vi.fn();
  useWorkbenchStore.setState({ openBillTab });
  useUserStore.setState({ userInfo: null });
  client.setQueryData(permissions, [inboxBroadcastAccess.permissions.listPage]);
  await render({ status: 'PENDING,PUBLISHING', revision: '1' });
  expect(JSON.parse(actions.listPage.mock.calls[0]?.[0].filters)).toEqual([
    { field: 'status', type: 'enum', operator: 'IN', values: ['PENDING', 'PUBLISHING'] },
  ]);
  expect(container.textContent).toContain(record.title);
  expect(container.textContent).toContain('拟稿人');
  expect(container.textContent).toContain('发布人');
  expect(button(record.title)).toBeUndefined();
  await update(() => {
    client.setQueryData(permissions, [
      inboxBroadcastAccess.permissions.listPage,
      inboxBroadcastAccess.permissions.detail,
    ]);
  });
  await update(() => button(record.title)!.click());
  expect(openBillTab).toHaveBeenCalledWith(
    'message',
    componentKeys.inboxBroadcastEdit,
    record.id,
    OperationType.VIEW,
  );
  await update(selectRow);
  expect(button('发布')).toBeUndefined();
  await render({ status: 'PUBLISHED', publishDate: '2026-09-01', revision: '2' });
  expect(actions.listPage.mock.lastCall?.[0].pageNum).toBe(1);
  expect(JSON.parse(actions.listPage.mock.lastCall?.[0].filters)).toEqual([
    { field: 'status', type: 'enum', operator: 'IN', values: ['PUBLISHED'] },
    { field: 'publishTime', type: 'date', operator: 'EQ', value: '2026-09-01' },
  ]);
  expect(container.querySelector<HTMLInputElement>('tbody tr.ant-table-row input')!.checked).toBe(
    false,
  );
});

it('本地未保存或版本不同时阻止发布，确认后以预览版本提交', async () => {
  await render(undefined, true);
  await update(selectRow);
  await update(() => button('发布')!.click());
  expect(actions.warning).toHaveBeenCalledWith(expect.stringContaining('未保存'));
  expect(actions.detail).not.toHaveBeenCalled();
  await render();
  actions.detail.mockResolvedValueOnce({ ...record, version: record.version + 1 });
  await update(() => button('发布')!.click());
  expect(actions.confirm).not.toHaveBeenCalled();
  expect(actions.warning).toHaveBeenCalledWith(expect.stringContaining('发生变化'));
  await update(() => button('发布')!.click());
  const options = actions.confirm.mock.lastCall![0];
  const preview = renderToStaticMarkup(options.description);
  expect(preview).toContain(record.content);
  expect(preview).toContain(record.expireTime);
  expect(preview).toContain('所有启用用户');
  expect(actions.publish).not.toHaveBeenCalled();
  await act(async () => {
    await options.onConfirm();
  });
  expect(actions.publish).toHaveBeenCalledExactlyOnceWith({
    id: record.id,
    version: record.version,
  });
});

it('过期失败公告说明禁用原因且不能重试', async () => {
  actions.listPage.mockResolvedValue({
    records: [{ ...record, status: 'FAILED', expireTime: '2000-01-01 00:00:00' }],
    total: 1,
  });
  await render();
  await update(selectRow);
  expect(button('重试发布')?.disabled).toBe(true);
  expect(container.textContent).toContain('消息已过期，无法重试发布');
  expect(actions.detail).not.toHaveBeenCalled();
});

it('首页切换定位后丢弃迟到的发布预览', async () => {
  let release!: () => void;
  actions.detail.mockImplementationOnce(
    () =>
      new Promise((resolve) => {
        release = () => resolve(record);
      }),
  );
  await render();
  await update(selectRow);
  await update(() => button('发布')!.click());
  expect(actions.detail).toHaveBeenCalledWith(record.id);
  await render({ status: 'FAILED', revision: '2' });
  await update(release);
  expect(actions.confirm).not.toHaveBeenCalled();
  expect(actions.publish).not.toHaveBeenCalled();
});
