// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { beforeEach, afterEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { OperationType } from '@/domain/common/page/types';
import type { DomainViewProps } from '@/domain/common/registry/domainExtensions';
import LeaveEditPage from './LeaveEditPage';
import type { LeaveDetail } from './api';

const mocks = vi.hoisted(() => ({
  detail: vi.fn(),
  save: vi.fn(),
  submit: vi.fn(),
  workspace: {
    workspaces: { office: { contentTabs: [{ key: 'leave-10' }] } },
    activateContentTab: vi.fn(),
    registerBeforeClose: vi.fn(),
    unregisterBeforeClose: vi.fn(),
    replaceContentTab: vi.fn(),
  },
}));
vi.mock('./api', () => ({ leaveApi: mocks }));
vi.mock('@/api/user', () => ({
  getCurrentPermissions: async () => [
    'demo:office:leave:save',
    'demo:office:leave:submit',
    'demo:office:leave:detail',
  ],
}));
vi.mock('@/domain/common/registry/domainExtensions', () => ({
  getDomainViewActions: () => [
    { key: 'workflow', label: '查看流程图' },
    { key: 'opinions', label: '查看审批意见' },
    { key: 'rounds', label: '审批轮次', dialog: true },
  ],
}));
vi.mock('@/stores/user', () => ({
  useUserStore: (select: (state: { userInfo: { id: string } }) => unknown) =>
    select({ userInfo: { id: '2' } }),
}));
vi.mock('@/stores/workbench', () => ({ useWorkbenchStore: { getState: () => mocks.workspace } }));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => async () => true,
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ fromError: vi.fn(), success: vi.fn() }),
}));
vi.mock('@/domain/common/registry/DomainView', () => ({
  DomainView: ({ context, resourceId, onSelectHistory, onBack }: DomainViewProps) => (
    <>
      <output
        data-testid="approval-mode"
        data-selection={context?.historySelection}
        data-instance={resourceId}
      >
        {context?.initialMode}
      </output>
      {context?.initialMode === 'rounds' && (
        <button type="button" onClick={() => onSelectHistory?.('opinions', '80')}>
          第一轮
        </button>
      )}
      <button type="button" onClick={onBack}>
        返回原单
      </button>
    </>
  ),
}));

let root: Root;
let container: HTMLDivElement;
let client: QueryClient;
let detail: LeaveDetail;
beforeEach(() => {
  installJsdomBrowserStubs();
  vi.clearAllMocks();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  detail = {
    id: '10',
    version: 1,
    number: 'LV-1',
    clientKey: 'client-1',
    orgId: '1',
    applicantId: '2',
    bizDate: '2026-09-26',
    leaveType: 'PERSONAL',
    startTime: '2026-09-27 09:00:00',
    endTime: '2026-09-27 18:00:00',
    days: 1,
    reason: '回归验收',
    billStatus: 'B',
    currentInstanceId: '100',
    attachments: [],
    retainedAttachmentIds: [],
  };
  mocks.detail.mockImplementation(async () => detail);
  mocks.submit.mockResolvedValue('10');
});
afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  container.remove();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});
async function settle() {
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 50));
  });
}
async function render(
  operationType: OperationType = OperationType.VIEW,
  billId: string | undefined = '10',
) {
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true }}>
          <LeaveEditPage
            appNumber="office"
            tabKey="leave-10"
            componentKey="demo/office/leave/edit"
            title="请假申请"
            billId={billId}
            operationType={operationType}
            active
          />
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
  await settle();
}
function button(label: string) {
  return [...container.querySelectorAll('button')].find(
    (item) => item.textContent?.replace(/\s/g, '') === label,
  );
}
async function refresh(value: Partial<LeaveDetail>) {
  detail = { ...detail, ...value };
  await act(async () => {
    await client.invalidateQueries({ queryKey: ['demo', 'leave', '10'] });
  });
  await settle();
}
it('新增页不展示尚未产生的单据状态', async () => {
  await render(OperationType.ADDNEW, undefined);
  expect(container.textContent).not.toContain('单据状态');
});

it('查看他人的驳回单仍为只读，不能重新提交或修改附件', async () => {
  detail = { ...detail, applicantId: '9', billStatus: 'A', lastOutcome: 'REJECTED' };
  await render();
  expect(button('提交')).toBeUndefined();
  expect(button('保存')).toBeUndefined();
  expect(container.querySelector('input[type=file]')).toBeNull();
});

it('驳回重填期间查看历史，返回后仍保留未保存的原因', async () => {
  detail = { ...detail, billStatus: 'A', lastOutcome: 'REJECTED' };
  await render();
  const reason = container.querySelector('textarea')!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value')!.set!.call(
      reason,
      '改为半天',
    );
    reason.dispatchEvent(new Event('input', { bubbles: true }));
  });
  await act(async () => button('查看审批意见')!.click());
  expect(container.querySelector('.sm-office-origin')).toHaveProperty('hidden', true);
  await act(async () => button('返回原单')!.click());
  await settle();
  expect(container.querySelector('textarea')).toHaveProperty('value', '改为半天');
});
it.each(['WITHDRAWN', 'REJECTED'])(
  '原查看页签在 %s 后恢复编辑与提交，审批通过仍只读',
  async (outcome) => {
    await render();
    expect(container.querySelector('textarea')).toHaveProperty('disabled', true);
    await refresh({ version: 2, billStatus: 'A', lastOutcome: outcome });
    expect(container.querySelector('textarea')).toHaveProperty('disabled', false);
    expect(button('保存')).toHaveProperty('disabled', false);
    expect(button('提交')).toHaveProperty('disabled', false);
    await refresh({ version: 3, billStatus: 'C', lastOutcome: 'APPROVED' });
    expect(container.querySelector('textarea')).toHaveProperty('disabled', true);
  },
);
it('同一命令失败重试复用 requestId，撤回后重新提交使用新 requestId', async () => {
  detail = { ...detail, billStatus: 'A', lastOutcome: 'WITHDRAWN' };
  mocks.submit.mockRejectedValueOnce(new Error('网络失败'));
  await render();
  const submit = async () => {
    await act(async () => button('提交')!.click());
    await settle();
  };
  await submit();
  await submit();
  expect(mocks.submit).toHaveBeenCalledTimes(2);
  const first = mocks.submit.mock.calls[0]![0];
  expect(first).not.toHaveProperty('billStatusName');
  expect(first.requestId).toBeTruthy();
  expect(mocks.submit.mock.calls[1]![0].requestId).toBe(first.requestId);
  await refresh({ version: 2, billStatus: 'B', lastOutcome: undefined });
  await refresh({ version: 3, billStatus: 'A', lastOutcome: 'WITHDRAWN' });
  await submit();
  expect(mocks.submit).toHaveBeenCalledTimes(3);
  expect(mocks.submit.mock.calls[2]![0].requestId).not.toBe(first.requestId);
});
it.each([
  ['查看流程图', 'workflow'],
  ['查看审批意见', 'opinions'],
])('业务单据通过“%s”进入带历史轮次授权的对应视图', async (label, mode) => {
  await render();
  await act(async () => button(label)!.click());
  await settle();
  expect(container.querySelector('[data-testid="approval-mode"]')?.textContent).toBe(mode);
});
it('明选历史轮次保留所选实例，返回后再从普通入口打开不沿用历史选择', async () => {
  await render();
  const view = () => container.querySelector('[data-testid="approval-mode"]')!;
  await act(async () => button('审批轮次')!.click());
  await act(async () => button('第一轮')!.click());
  expect(view().getAttribute('data-instance')).toBe('80');
  expect(view().getAttribute('data-selection')).toBe('explicit');
  await act(async () => button('返回原单')!.click());
  await act(async () => button('查看审批意见')!.click());
  expect(view().getAttribute('data-selection')).toBeNull();
});
