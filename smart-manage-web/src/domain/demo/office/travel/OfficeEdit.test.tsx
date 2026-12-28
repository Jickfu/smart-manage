// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { beforeEach, afterEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { OperationType } from '@/domain/common/page/types';
import type { DomainViewProps } from '@/domain/common/registry/domainExtensions';
import OfficeEdit from './OfficeEdit';
import OfficeList from './OfficeList';
import { travelAccess } from './permissions';
import { expenseAccess } from '../expense/permissions';
import TravelApprovalView from './TravelApprovalView';
import type { OfficeKind, TravelDocument } from './api';
import { progressLabel } from '../common/progress';

const mocks = vi.hoisted(() => ({
  warning: vi.fn(),
  detail: vi.fn(),
  list: vi.fn(),
  save: vi.fn(),
  submit: vi.fn(),
  snapshot: vi.fn(),
  workspace: {
    workspaces: { office: { contentTabs: [{ key: 'trip' }] } },
    registerBeforeClose: vi.fn(),
    openBillTab: vi.fn(),
    unregisterBeforeClose: vi.fn(),
  },
}));
vi.mock('./api', () => ({ travelApi: mocks }));
vi.mock('@/domain/common/registry/DomainView', () => ({
  DomainView: ({ onBack }: DomainViewProps) => (
    <button type="button" onClick={onBack}>
      返回原单
    </button>
  ),
}));
vi.mock('@/domain/common/registry/domainExtensions', () => ({
  getDomainViewActions: () => [
    { key: 'workflow', label: '查看流程图' },
    { key: 'opinions', label: '查看审批意见' },
  ],
}));
vi.mock('@/api/user', () => ({
  getCurrentPermissions: async () => [
    'demo:office:travel:listPage',
    'demo:office:travel:save',
    'demo:office:travel:detail',
    'demo:office:travel:submit',
    'demo:office:expense:save',
    'demo:office:expense:detail',
    'demo:office:expense:listPage',
  ],
}));
vi.mock('@/stores/user', () => ({
  useUserStore: (select: (state: { userInfo: { id: string } }) => unknown) =>
    select({ userInfo: { id: '3' } }),
}));
vi.mock('@/stores/workbench', () => ({ useWorkbenchStore: { getState: () => mocks.workspace } }));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => async () => true,
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ fromError: vi.fn(), success: vi.fn(), warning: mocks.warning }),
}));

let root: Root;
let container: HTMLDivElement;
let client: QueryClient;
const detail: TravelDocument = {
  id: '101',
  number: 'TR-TEST',
  version: 4,
  orgId: '1',
  orgName: '研发部',
  applicantId: '3',
  applicantName: '经办人',
  clientKey: '616d0356-0fc0-4b96-b289-c2d643a6be6a',
  billStatus: 'A',
  bizDate: '2026-11-02',
  departure: '南京',
  destination: '上海',
  startDate: '2026-11-02',
  endDate: '2026-11-04',
  reason: '业务出差',
  estimatedAmount: '200.30',
  entries: [{ amount: '200.30', item: '交通', costDate: '2026-11-02' }],
};
beforeEach(() => {
  installJsdomBrowserStubs();
  vi.clearAllMocks();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  client.setQueryData(['current-user-permissions', travelAccess.prefix], ['*']);
  client.setQueryData(['current-user-permissions', expenseAccess.prefix], ['*']);
  mocks.detail.mockImplementation(async (kind: OfficeKind) =>
    kind === 'travel'
      ? detail
      : {
          ...detail,
          number: 'EX-TEST',
          sourceNumber: 'TR-1',
          actualAmount: '200.30',
          attachments: [],
        },
  );
  mocks.submit.mockRejectedValue(new Error('校验失败'));
  mocks.save.mockRejectedValue(new Error('校验失败'));
  mocks.list.mockResolvedValue({ records: [], total: 0 });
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
    await new Promise((resolve) => setTimeout(resolve, 60));
  });
}
async function render(kind: OfficeKind | 'snapshot' | 'list') {
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true }}>
          {kind === 'snapshot' ? (
            <TravelApprovalView
              active
              resourceId="900"
              context={{ businessId: '101' }}
              sidePanel={<input aria-label="审批意见" />}
            />
          ) : kind === 'list' ? (
            <OfficeList
              kind="travel"
              active
              componentKey="demo/office/travel"
              appNumber="office"
              title="出差申请"
              tabKey="trip-list"
            />
          ) : (
            <OfficeEdit
              active
              kind={kind}
              componentKey={'demo/office/' + kind + '/edit'}
              appNumber="office"
              title="差旅"
              tabKey="trip"
              billId="101"
              operationType={OperationType.EDIT}
            />
          )}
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

it('列表授权缺失时不发出差查询，重试先刷新授权', async () => {
  const key = ['current-user-permissions', travelAccess.prefix];
  client.setQueryData(key, [travelAccess.permissions.detail]);
  mocks.list.mockResolvedValue({ total: 1, records: [detail] });
  await render('list');
  expect(mocks.list).not.toHaveBeenCalled();
  expect(container.textContent).toContain('没有查看单据列表的权限');
  await act(async () => button('重试')!.click());
  await settle();
  await settle();
  expect(mocks.list).toHaveBeenCalledTimes(1);
  expect(container.textContent).toContain('TR-TEST');
});

it('报销详情权撤销后不能借保存权继续补录，恢复后再加载', async () => {
  await render('expense');
  expect(button('保存')?.disabled).toBe(false);
  const key = ['current-user-permissions', expenseAccess.prefix];
  client.setQueryData(key, [expenseAccess.permissions.save]);
  await render('expense');
  expect(container.textContent).toContain('没有查看单据详情的权限');
  expect(button('保存')).toBeUndefined();
  expect(mocks.detail).toHaveBeenCalledTimes(1);
  client.setQueryData(key, [expenseAccess.permissions.detail]);
  await render('expense');
  expect(button('保存')).toBeUndefined();
  expect(container.querySelector('textarea')).toHaveProperty('disabled', true);
});

it('出差申请查看权收回后重新授权，必须重新选择审批对象', async () => {
  mocks.list.mockResolvedValue({ total: 1, records: [{ ...detail, currentInstanceId: '100' }] });
  await render('list');
  const checkbox = () => container.querySelector<HTMLInputElement>('tr[data-row-key="101"] input');
  await act(async () => checkbox()!.click());
  expect(button('查看流程图')!.disabled).toBe(false);
  const permissions = ['current-user-permissions', travelAccess.prefix];
  client.setQueryData(permissions, [travelAccess.permissions.list]);
  await render('list');
  expect(checkbox()).toBeNull();
  client.setQueryData(permissions, ['*']);
  await render('list');
  expect(checkbox()?.checked).toBe(false);
  expect(button('查看流程图')!.disabled).toBe(true);
});
it('出差申请有审批实例时显示查看命令，报销单不接入', async () => {
  mocks.detail.mockResolvedValue({ ...detail, currentInstanceId: '100' });
  await render('travel');
  expect(button('查看流程图')).toBeDefined();
  expect(button('查看审批意见')).toBeDefined();
  await render('expense');
  expect(button('查看流程图')).toBeUndefined();
  expect(button('查看审批意见')).toBeUndefined();
});
it('即使以编辑模式打开，他人的出差申请也不允许保存或提交', async () => {
  mocks.detail.mockResolvedValue({ ...detail, applicantId: '9' });
  await render('travel');
  expect(button('提交')).toBeUndefined();
  expect(button('保存')).toBeUndefined();
});

it('出差提交只传预计费用明细，业务金额由服务端计算，失败重试复用请求号', async () => {
  await render('travel');
  expect(button('查看流程图')).toBeUndefined();
  await act(async () => button('提交')!.click());
  await settle();
  await act(async () => button('提交')!.click());
  await settle();
  expect(mocks.warning).not.toHaveBeenCalled();
  expect(mocks.submit).toHaveBeenCalledTimes(2);
  const payload = mocks.submit.mock.calls[0]![0];
  expect(payload.entries).toEqual(detail.entries);
  expect(payload.requestId).toBeTruthy();
  expect(mocks.submit.mock.calls[1]![0].requestId).toBe(payload.requestId);
  expect(payload).not.toHaveProperty('estimatedAmount');
  expect(payload).not.toHaveProperty('applicantId');
  client.setQueryData(['demo', 'travel', '101'], {
    ...detail,
    version: 5,
    lastOutcome: 'REJECTED',
    currentInstanceId: '212',
  });
  await settle();
  await act(async () => button('提交')!.click());
  await settle();
  expect(mocks.submit.mock.calls[2]![0].requestId).not.toBe(payload.requestId);
  expect(mocks.submit.mock.calls[2]![0].version).toBe(5);
});

it('出差起止同一天允许保存，大额费用精确到分，超出两位小数禁止保存', async () => {
  mocks.detail.mockResolvedValue({ ...detail, endDate: detail.startDate });
  await render('travel');
  const input = container.querySelector<HTMLInputElement>('input[role="spinbutton"]')!;
  const saveAmount = async (value: string) => {
    await act(async () => {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, value);
      input.dispatchEvent(new Event('input', { bubbles: true }));
    });
    await act(async () => button('保存')!.click());
    await settle();
  };
  await saveAmount('0.001');
  expect(mocks.save).not.toHaveBeenCalled();
  await saveAmount('99999999999999.99');
  expect(mocks.save.mock.calls[0]![1].entries).toEqual([
    { ...detail.entries[0], amount: '99999999999999.99' },
  ]);
});

it('报销保存只补录实际费用和票据，不向服务端回传来源行程或请求生成报销单', async () => {
  await render('expense');
  expect(button('提交')).toBeUndefined();
  expect(container.querySelector('textarea')).toHaveProperty('disabled', true);
  await act(async () => button('保存')!.click());
  await settle();
  expect(mocks.warning).not.toHaveBeenCalled();
  expect(mocks.save).toHaveBeenCalledWith('expense', {
    id: '101',
    version: 4,
    entries: detail.entries,
    attachmentIds: [],
    attachmentUploadSessions: {},
  });
});

it('办理出差任务时使用该轮只读快照且右侧意见可输入', async () => {
  mocks.snapshot.mockResolvedValue({ ...detail, billStatus: 'B' });
  await render('snapshot');
  expect(container.textContent).toContain('本轮提交的单据详情');
  expect(container.textContent).toContain('提交时状态');
  expect(mocks.snapshot).toHaveBeenCalledWith('101', '900', false);
  expect(container.querySelector('textarea')).toHaveProperty('disabled', true);
  expect(container.querySelector('[aria-label="审批意见"]')).toHaveProperty('disabled', false);
  expect(button('保存')).toBeUndefined();
});

it('列表展示本轮状态，结束后不再显示待办节点', () => {
  expect(progressLabel({ round: 2, state: 'RUNNING', currentNode: '经理审批' })).toBe(
    '第 2 轮 · 运行中 · 经理审批',
  );
  expect(progressLabel({ round: 2, state: 'APPROVED', currentNode: '结束' })).toBe(
    '第 2 轮 · 通过',
  );
});

it('原申请仅跳转到当前审批轮次且经报销单列表授权的草稿', async () => {
  mocks.detail.mockResolvedValue({
    ...detail,
    billStatus: 'C',
    lastOutcome: 'APPROVED',
    currentInstanceId: '900',
  });
  mocks.list.mockResolvedValue({
    records: [{ ...detail, id: '150', number: 'EX-20', sourceId: '101', sourceInstanceId: '900' }],
  });
  await render('travel');
  await settle();
  expect(mocks.list).toHaveBeenCalledWith('expense', {
    sourceId: '101',
    sourceInstanceId: '900',
    pageNum: 1,
    pageSize: 1,
  });
  await act(async () => button('查看报销单EX-20')!.click());
  expect(mocks.workspace.openBillTab).toHaveBeenCalledWith(
    'office',
    'demo/office/expense/edit',
    '150',
    OperationType.EDIT,
  );
  await act(async () => {
    client.setQueryData(['demo', 'expense', 'by-source', '101', '900'], {
      records: [{ id: '151', number: 'EX-21', sourceId: '101', sourceInstanceId: '800' }],
    });
  });
  await settle();
  expect(container.textContent).not.toContain('查看报销单');
});

it('从审批意见返回后，原单能打开查看期间同一轮次新生成的报销草稿', async () => {
  const submitted = { ...detail, billStatus: 'B', currentInstanceId: '900' };
  mocks.detail.mockResolvedValue(submitted);
  await render('travel');
  await vi.waitFor(() => expect(mocks.list).toHaveBeenCalledTimes(1));
  expect(button('查看报销单EX-20')).toBeUndefined();
  await act(async () => button('查看审批意见')!.click());
  mocks.detail.mockResolvedValue({ ...submitted, billStatus: 'C', lastOutcome: 'APPROVED' });
  mocks.list.mockResolvedValue({
    records: [{ id: '150', number: 'EX-20', sourceId: '101', sourceInstanceId: '900' }],
  });
  await act(async () => button('返回原单')!.click());
  await settle();
  expect(button('查看报销单EX-20')).toBeDefined();
});

it.each([undefined, 'REJECTED', 'WITHDRAWN', 'TERMINATED'])(
  '审批未结束或未获批时仍可打开本轮已生成的报销草稿（%s）',
  async (lastOutcome) => {
    mocks.detail.mockResolvedValue({
      ...detail,
      billStatus: lastOutcome ? 'A' : 'B',
      lastOutcome,
      currentInstanceId: '900',
    });
    mocks.list.mockResolvedValue({
      records: [{ id: '150', number: 'EX-20', sourceId: '101', sourceInstanceId: '900' }],
    });
    await render('travel');
    await vi.waitFor(() => expect(button('查看报销单EX-20')).toBeDefined());
  },
);

it.each([expenseAccess.permissions.list, expenseAccess.permissions.detail])(
  '只有单项报销权限（%s）时不能从出差单查询报销草稿',
  async (permission) => {
    client.setQueryData(['current-user-permissions', expenseAccess.prefix], [permission]);
    mocks.detail.mockResolvedValue({
      ...detail,
      billStatus: 'B',
      currentInstanceId: '900',
    });
    await render('travel');
    await settle();
    await act(async () => button('查看审批意见')!.click());
    await act(async () => button('返回原单')!.click());
    await settle();
    expect(mocks.list).not.toHaveBeenCalled();
    expect(container.textContent).not.toContain('查看报销单');
  },
);
