// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import LeaveApprovalView from '../leave/LeaveApprovalView';
import TravelApprovalView from '../travel/TravelApprovalView';

const load = vi.hoisted(() => vi.fn());
vi.mock('../leave/api', () => ({ leaveApi: { businessApproval: load, approval: load } }));
vi.mock('../travel/api', () => ({ travelApi: { snapshot: load } }));
vi.mock('@/domain/common/attachment/BusinessAttachmentPanel', () => ({
  BusinessAttachmentPanel: () => <div>单据附件</div>,
}));
vi.mock('@/domain/common/page/edit/EditPage', () => ({
  default: ({
    initialValues,
    sidePanel,
  }: {
    initialValues: { reason?: string };
    sidePanel?: React.ReactNode;
  }) => (
    <div>
      {initialValues.reason}
      {sidePanel}
    </div>
  ),
}));

const back = vi.fn();
let client: QueryClient;
let root: Root;
let host: HTMLDivElement;
beforeEach(() => {
  installJsdomBrowserStubs();
  vi.resetAllMocks();
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
});
afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  host.remove();
  vi.unstubAllGlobals();
});
async function render(kind: string, fromBill: boolean, active = true) {
  const View = kind === 'leave' ? LeaveApprovalView : TravelApprovalView;
  await act(async () =>
    root.render(
      <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
        <QueryClientProvider client={client}>
          <View
            active={active}
            resourceId="95"
            context={{ businessId: '8', businessAuthorized: String(fromBill) }}
            onBack={back}
            sidePanel={<span>意见与路线</span>}
            unavailableContent={!fromBill && <span>未提交的草稿</span>}
          />
        </QueryClientProvider>
      </ConfigProvider>,
    ),
  );
}
async function waitForText(text: string) {
  await vi.waitFor(async () => {
    await act(async () => new Promise<void>((resolve) => setTimeout(resolve, 10)));
    expect(host.textContent).toContain(text);
  });
}
async function click(label: string) {
  const button = [...host.querySelectorAll('button')].find(
    (item) => item.textContent?.replace(/\s/g, '') === label,
  );
  await act(async () => button!.click());
}
function expectHidden() {
  expect(host.textContent).not.toContain('上次材料');
  expect(host.textContent).not.toContain('意见与路线');
}
const forbidden = new ApiError({ source: 'HTTP', httpStatus: 403, message: '已无权限' });
it.each(['leave', 'travel'])(
  '%s 重开原单必须复核快照，拒绝或重试期间隐藏上次材料和侧栏',
  async (kind) => {
    client.setQueryData(['demo', kind, 'snapshot', '8', '95', true], {
      reason: '上次材料',
      billStatus: 'B',
    });
    let reject!: (error: Error) => void;
    let resolve!: (value: object) => void;
    load
      .mockReturnValueOnce(
        new Promise((_, fail) => {
          reject = fail;
        }),
      )
      .mockRejectedValueOnce(new Error('网络中断'))
      .mockReturnValueOnce(
        new Promise((success) => {
          resolve = success;
        }),
      );
    await render(kind, true);
    expectHidden();
    expect(load).toHaveBeenCalledOnce();
    await act(async () => reject(forbidden));
    await waitForText('加载失败');
    expectHidden();
    await click('返回');
    expect(back).toHaveBeenCalledOnce();
    await click('重试');
    await waitForText('加载失败');
    expectHidden();
    await click('重试');
    expect(load).toHaveBeenCalledTimes(3);
    expectHidden();
    await act(async () => resolve({ reason: '本次材料', billStatus: 'B' }));
    await waitForText('本次材料');
    expect(host.textContent).toContain('意见与路线');
  },
);
it.each(['leave', 'travel'])('%s 消息任务失去材料读取权时保留本人草稿', async (kind) => {
  client.setQueryData(['demo', kind, 'snapshot', '8', '95', false], {
    reason: '上次材料',
    billStatus: 'B',
  });
  load.mockRejectedValueOnce(forbidden);
  await render(kind, false);
  expectHidden();
  await waitForText('加载失败');
  expectHidden();
  expect(host.textContent).toContain('未提交的草稿');
});
it.each(['leave', 'travel'])('%s 仅在后台挂载的原单激活后应读取新快照', async (kind) => {
  client.setQueryData(['demo', kind, 'snapshot', '8', '95', true], {
    reason: '上次材料',
    billStatus: 'B',
  });
  load.mockResolvedValueOnce({ reason: '本次材料', billStatus: 'B' });
  await render(kind, true, false);
  expectHidden();
  expect(load).not.toHaveBeenCalled();
  await render(kind, true);
  expect(load).toHaveBeenCalledOnce();
  await waitForText('本次材料');
});
