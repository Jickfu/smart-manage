// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { ApiError } from '@/api/ApiError';
import type { DomainViewProps } from '@/domain/common/registry/domainExtensions';
import type { InstanceDetail } from '../runtime/types';
import { runtimeApi, runtimeKeys } from '../runtime/api';
import { useUserStore } from '@/stores/user';
import TaskPreview from './TaskPreview';
import TaskCenter from './TaskCenter';
import ApprovalView from './ApprovalView';

const mocks = vi.hoisted(() => ({
  snapshotAvailable: true,
  confirm: vi.fn(),
  feedback: { success: vi.fn(), warning: vi.fn(), fromError: vi.fn() },
  back: vi.fn(),
  dirty: vi.fn(),
  completed: vi.fn(),
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => mocks.confirm,
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => mocks.feedback,
}));
vi.mock('../runtime/RuntimeGraph', () => ({
  default: () => <div>本轮流程图内容</div>,
}));
vi.mock('@/domain/common/registry/DomainView', () => ({
  DomainView: ({
    sidePanel,
    headerActions,
    resourceId,
    context,
    viewKey,
  }: DomainViewProps & { viewKey: string }) =>
    mocks.snapshotAvailable ? (
      <article>
        <h2>
          {viewKey} {resourceId} {context?.businessId} {context?.businessType}
        </h2>
        {headerActions?.map((action) => (
          <button
            type="button"
            key={action.key}
            onClick={action.onClick}
            disabled={action.disabled}
          >
            {action.label}
          </button>
        ))}
        {sidePanel}
      </article>
    ) : (
      <div>单据快照不可用</div>
    ),
}));
vi.mock('@/api/request', () => ({ default: { post: vi.fn() } }));
let client: QueryClient;
let container: HTMLDivElement;
let root: Root;
let record: InstanceDetail;
const account = {
  id: '7',
  username: 'tester',
  name: '测试用户',
  avatar: '',
  themeColor: '',
  administrator: false,
  assignments: [],
};
beforeEach(() => {
  useUserStore.getState().setUserInfo({ ...account, currentOrgId: '10' });
  mocks.snapshotAvailable = true;
  vi.clearAllMocks();
  installJsdomBrowserStubs();
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  const task = {
    id: 'task-1',
    instanceId: '100',
    number: 'QD001',
    businessType: 'example.office.bill',
    businessId: '200',
    orgId: '3',
    nodeId: 'approval-1',
    nodeName: '主管审批',
    nodeType: 'approval',
    applicantName: '申请人',
    assigneeId: '4',
    assigneeName: '审批人',
    version: 3,
    createTime: '2026-10-01 12:00:00',
  };
  record = {
    ...task,
    approvalViewKey: 'approval:example.office.bill',
    id: '100',
    applicantId: '7',
    round: 2,
    definitionName: '请假审批',
    publishedVersion: 1,
    status: 'RUNNING',
    currentNodeId: task.nodeId,
    currentNodeName: task.nodeName,
    version: 4,
    updateTime: task.createTime,
    model: '{}',
    canWithdraw: false,
    myTaskId: task.id,
    logs: [
      {
        id: 'event-1',
        instanceId: '100',
        businessType: task.businessType,
        businessId: task.businessId,
        number: 'QD001',
        action: '同意（申请人与审批人为同一人）',
        opinion: '同意（自动审批）',
        createTime: task.createTime,
      },
    ],
    tasks: [
      { ...task, status: 'TODO' },
      {
        ...task,
        id: 'task-2',
        status: 'DONE',
        approved: true,
        assigneeId: '7',
        assigneeName: '申请人',
      },
    ],
  };
  vi.spyOn(runtimeApi, 'personalDetail').mockImplementation(async () => record);
  mocks.confirm.mockImplementation(async ({ onConfirm }) => {
    await onConfirm?.();
    return true;
  });
});
afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  useUserStore.getState().clearUser();
  container.remove();
  vi.restoreAllMocks();
});
async function renderView(context?: Record<string, string>, active = true) {
  if (!client.getQueryData(runtimeKeys.personalDetail('100'))) {
    client.setQueryData(runtimeKeys.personalDetail('100'), record);
  }
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          <ApprovalView
            resourceId="100"
            active={active}
            context={context}
            onBack={mocks.back}
            onDirtyChange={mocks.dirty}
            onCompleted={mocks.completed}
          />
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
}
async function mount(context?: Record<string, string>) {
  await renderView(context);
  await waitForText('同意（自动审批）');
}
const button = (label: string) =>
  [...container.querySelectorAll('button')].find(
    (element) => element.textContent?.replace(/\s/g, '') === label,
  );
async function click(label: string) {
  const target = button(label);
  expect(target).toBeDefined();
  await act(async () => target!.click());
}
async function waitForText(text: string) {
  await vi.waitFor(async () => {
    await act(async () => new Promise<void>((resolve) => setTimeout(resolve, 10)));
    expect(document.body.textContent).toContain(text);
  });
}
async function edit(value: string) {
  const input = container.querySelector('textarea')!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value')!.set!.call(
      input,
      value,
    );
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
}
it('按后端标识挂载已发布单据审批页，以实例所属单据覆盖外部上下文', async () => {
  record = {
    ...record,
    businessType: 'demo.office.travel',
    approvalViewKey: 'approval:publishedBill',
  };
  await mount({ businessType: 'other', businessId: '500' });
  expect(container.textContent).toContain('approval:publishedBill 100 200 demo.office.travel');
});
it('按当前轮次与席位办理，同节点已投票者和自动意见清晰可见', async () => {
  const complete = vi.spyOn(runtimeApi, 'complete').mockResolvedValue();
  await mount({ tab: 'TODO', taskId: 'task-1' });
  expect(container.textContent).toContain('approval:example.office.bill 100 200');
  expect(container.textContent).toContain('同意（自动审批）');
  expect(container.textContent).toContain('1 / 2 人已办');
  await click('驳回');
  expect(mocks.feedback.warning).toHaveBeenCalledWith('请填写驳回原因');
  expect(complete).not.toHaveBeenCalled();
  await edit(' 请修订 ');
  expect(mocks.dirty).toHaveBeenCalledWith(true);
  await click('驳回');
  expect(complete).toHaveBeenCalledWith({
    id: 'task-1',
    version: 3,
    approved: false,
    opinion: '请修订',
    requestId: expect.any(String),
  });
  expect(mocks.dirty).toHaveBeenLastCalledWith(false);
  expect(mocks.completed).toHaveBeenCalledTimes(1);
  expect(button('同意')).toBeUndefined();
});
it('人工节点的办理内容必填，不出现驳回', async () => {
  record.tasks[0]!.nodeType = 'manual';
  const complete = vi.spyOn(runtimeApi, 'complete').mockResolvedValue();
  await mount();
  expect(container.querySelector('textarea')?.maxLength).toBe(2000);
  expect(button('驳回')).toBeUndefined();
  await click('完成');
  expect(complete).not.toHaveBeenCalled();
  await edit('补充说明');
  await click('完成');
  expect(complete).toHaveBeenCalledWith(
    expect.objectContaining({ opinion: '补充说明', approved: true }),
  );
});
it('改派后无权访问的旧任务不再展示快照和办理操作，保留自己的未提交意见供复制', async () => {
  await mount({ tab: 'TODO', taskId: 'task-1' });
  await edit('我填写的意见');
  vi.mocked(runtimeApi.personalDetail).mockRejectedValue(
    new ApiError({ source: 'API', apiCode: 100403, message: '无权访问' }),
  );
  await act(async () => {
    await client.invalidateQueries({ queryKey: runtimeKeys.all });
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(container.textContent).not.toContain('approval:example.office.bill');
  expect(container.textContent).not.toContain('同意（自动审批）');
  expect(container.querySelector('textarea')?.value).toBe('我填写的意见');
  expect(container.querySelector('textarea')?.readOnly).toBe(true);
  expect(button('同意')).toBeUndefined();
  expect(mocks.dirty).toHaveBeenLastCalledWith(true);
});
it.each(['改派', '失权', '首票后撤回', '网络失败'])(
  '%s后关闭旧确认框，须在材料重新可用后从页面发起重试',
  async (scenario) => {
    record.canWithdraw = true;
    const withdrawing = scenario === '首票后撤回';
    const command = vi
      .spyOn(runtimeApi, withdrawing ? 'withdraw' : 'complete')
      .mockRejectedValue(new Error('命令失败'));
    await mount({ tab: withdrawing ? 'STARTED' : 'TODO', taskId: 'task-1' });
    if (!withdrawing) await edit('本人草稿');
    if (scenario === '改派')
      vi.mocked(runtimeApi.personalDetail).mockResolvedValue({ ...record, myTaskId: undefined });
    if (scenario === '失权')
      vi.mocked(runtimeApi.personalDetail).mockRejectedValue(
        new ApiError({ source: 'HTTP', httpStatus: 403, message: '已改派' }),
      );
    if (withdrawing)
      vi.mocked(runtimeApi.personalDetail).mockResolvedValue({ ...record, canWithdraw: false });
    // 公共确认框在异步回调拒绝时仍保留原操作。
    let retryable = false;
    mocks.confirm.mockImplementation(async ({ onConfirm }) => {
      try {
        await onConfirm();
      } catch {
        retryable = true;
      }
    });
    await click(withdrawing ? '撤回' : '同意');
    await vi.waitFor(async () => {
      await act(async () => new Promise((resolve) => setTimeout(resolve, 10)));
      expect(runtimeApi.personalDetail).toHaveBeenCalledTimes(2);
      if (!withdrawing) expect(container.querySelector('textarea')?.value).toBe('本人草稿');
    });
    expect(command).toHaveBeenCalledOnce();
    expect(retryable).toBe(false);
    expect(mocks.feedback.fromError).toHaveBeenCalledOnce();
    if (scenario === '网络失败') {
      command.mockResolvedValue(undefined);
      await click('同意');
      expect(command).toHaveBeenCalledTimes(2);
      expect(command.mock.calls[1]).toEqual(command.mock.calls[0]);
      expect(mocks.completed).toHaveBeenCalledOnce();
    }
  },
);
it('撤回后刷新失败时不能继续办理旧的人工任务', async () => {
  record.canWithdraw = true;
  record.tasks[0]!.nodeType = 'manual';
  vi.spyOn(runtimeApi, 'withdraw').mockResolvedValue();
  await mount();
  vi.mocked(runtimeApi.personalDetail).mockRejectedValue(new Error('刷新失败'));
  await edit('办理说明');
  await click('撤回');
  expect(mocks.confirm).toHaveBeenCalledWith(
    expect.objectContaining({ description: expect.stringContaining('未提交的内容将丢失') }),
  );
  expect(button('完成')).toBeUndefined();
  expect(button('撤回')).toBeUndefined();
  expect(container.querySelector('textarea')).toBeNull();
});
it('参与资格快速复查返回相同内容时仍重新加载材料，保留本人草稿', async () => {
  await mount({ tab: 'TODO', taskId: 'task-1' });
  await edit('本人草稿');
  const previous = container.querySelector('article');
  await act(async () => {
    // 同一次渲染内完成复查，组件看不到中间的加载状态。
    client.setQueryData(runtimeKeys.personalDetail('100'), record, { updatedAt: Date.now() + 1 });
    await new Promise((resolve) => setTimeout(resolve, 10));
  });
  expect(container.querySelector('article')).not.toBe(previous);
  expect(container.querySelector('textarea')?.value).toBe('本人草稿');
});
it('旧待办失效后保留未提交的文字，不能在下一个审批步骤沿用', async () => {
  await mount();
  await edit('未提交的意见');
  mocks.confirm.mockResolvedValue(false);
  await click('返回');
  expect(mocks.back).not.toHaveBeenCalled();
  await act(async () => {
    client.setQueryData(runtimeKeys.personalDetail('100'), {
      ...record,
      myTaskId: 'next',
      tasks: [{ ...record.tasks[0], id: 'next' }],
    });
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(container.querySelector('textarea')?.value).toBe('未提交的意见');
  expect(container.querySelector('textarea')?.readOnly).toBe(true);
  expect(button('同意')).toBeUndefined();
});
it.each<Record<string, string>>([
  { tab: 'DONE' },
  { tab: 'TODO', taskId: 'another' },
  { actionPayload: 'another' },
])('历史任务入口只读 %o', async (context) => {
  record.canWithdraw = true;
  await mount(context);
  expect(container.querySelector('textarea')).toBeNull();
  expect(button('撤回')).toBeUndefined();
});
it('任务通知只办理通知中的席位', async () => {
  await mount({ actionPayload: 'task-1' });
  expect(button('同意')).toBeDefined();
});
it.each([
  ['同意', false],
  ['同意', true],
  ['撤回', false],
  ['撤回', true],
] as const)('材料页卸载后旧的“%s”确认失效，重新挂载同一材料为 %s', async (label, remount) => {
  record.canWithdraw = label === '撤回';
  const context = { tab: record.canWithdraw ? 'STARTED' : 'TODO', taskId: 'task-1' };
  const command = vi
    .spyOn(runtimeApi, record.canWithdraw ? 'withdraw' : 'complete')
    .mockResolvedValue();
  await mount(context);
  if (!record.canWithdraw) await edit('本人草稿');
  mocks.confirm.mockImplementationOnce(() => new Promise(() => {}));
  await click(label);
  const confirmation = mocks.confirm.mock.calls[0]![0];
  mocks.snapshotAvailable = false;
  await renderView(context);
  await waitForText('单据快照不可用');
  if (remount) {
    mocks.snapshotAvailable = true;
    await renderView(context);
    expect(button(label)).toBeDefined();
  }
  await act(async () => confirmation.onConfirm());
  expect(command).not.toHaveBeenCalled();
  expect(mocks.feedback.warning).toHaveBeenCalledWith('审批材料已变化，请重新核对后操作。');
  if (remount) {
    if (!record.canWithdraw) expect(container.querySelector('textarea')?.value).toBe('本人草稿');
    await click(label);
    expect(command).toHaveBeenCalledOnce();
  }
});
it('从原单查看流程图时，快照未授权前不能打开图形弹框', async () => {
  mocks.snapshotAvailable = false;
  const context = { businessAuthorized: 'true', initialMode: 'workflow' };
  await renderView(context);
  await waitForText('单据快照不可用');
  expect(document.body.textContent).not.toContain('本轮流程图内容');
  mocks.snapshotAvailable = true;
  await renderView(context);
  await waitForText('本轮流程图内容');
  mocks.snapshotAvailable = false;
  await renderView(context);
  await waitForText('单据快照不可用');
  expect(document.body.textContent).not.toContain('本轮流程图内容');
});
it('原单在后台页签首次挂载时不查询，激活时重新核验长期缓存中的参与资格', async () => {
  const context = { businessAuthorized: 'true', initialMode: 'opinions' };
  await renderView(context, false);
  expect(runtimeApi.personalDetail).not.toHaveBeenCalled();
  expect(button('同意')).toBeUndefined();
  expect(container.textContent).not.toContain('同意（自动审批）');
  await mount(context);
  await waitForText('同意（自动审批）');
  expect(runtimeApi.personalDetail).toHaveBeenCalledOnce();
});
it('从业务单据重新进入时必须复核参与资格，缓存不能提前显示旧意见或撤回入口', async () => {
  record.canWithdraw = true;
  let rejectCheck!: (error: unknown) => void;
  vi.mocked(runtimeApi.personalDetail).mockImplementationOnce(
    () =>
      new Promise((_, reject) => {
        rejectCheck = reject;
      }),
  );
  await renderView({ businessAuthorized: 'true', initialMode: 'opinions' });
  expect(container.textContent).not.toContain('同意（自动审批）');
  expect(button('撤回')).toBeUndefined();
  await act(async () => {
    rejectCheck(new Error('复核失败'));
    await new Promise((resolve) => setTimeout(resolve, 10));
  });
  expect(container.textContent).not.toContain('同意（自动审批）');
  expect(button('撤回')).toBeUndefined();
  await click('重试');
  await waitForText('同意（自动审批）');
  expect(button('同意')).toBeUndefined();
  expect(button('撤回')).toBeDefined();
});
it('申请人收到的进度通知不会打开其他待办的办理操作', async () => {
  await mount({ actionPayload: '' });
  expect(button('同意')).toBeUndefined();
});
it.each<Record<string, string>>([{ tab: 'TODO', taskId: 'task-1' }, { actionPayload: 'task-1' }])(
  '重新打开消息中心任务 %o 时必须先复核资格，不能展示缓存的审批记录或操作',
  async (context) => {
    let rejectCheck!: (error: unknown) => void;
    vi.mocked(runtimeApi.personalDetail).mockImplementationOnce(
      () =>
        new Promise((_, reject) => {
          rejectCheck = reject;
        }),
    );
    await renderView(context);
    expect(container.textContent).not.toContain('同意（自动审批）');
    expect(button('同意')).toBeUndefined();
    await act(async () =>
      rejectCheck(new ApiError({ source: 'HTTP', httpStatus: 403, message: '已改派' })),
    );
    await waitForText('加载失败');
    expect(container.textContent).not.toContain('同意（自动审批）');
    await click('重试');
    await waitForText('同意（自动审批）');
    expect(button('同意')).toBeDefined();
  },
);
it('撤回按本轮实例及版本申请，挂起时不出现办理按钮', async () => {
  record.status = 'SUSPENDED';
  record.canWithdraw = true;
  const withdraw = vi.spyOn(runtimeApi, 'withdraw').mockResolvedValue();
  await mount({ tab: 'STARTED' });
  expect(button('同意')).toBeUndefined();
  await click('撤回');
  expect(withdraw).toHaveBeenCalledWith({ id: '100', version: 4, requestId: expect.any(String) });
  expect(button('撤回')).toBeUndefined();
});

it('待处理预览展示申请人、节点、本轮和最新单号及创建时间', async () => {
  client.setQueryData([...runtimeKeys.mine('TODO'), 'preview'], {
    records: [{ ...record.tasks[0], currentNumber: 'QD002' }],
  });
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <TaskPreview active />
      </QueryClientProvider>,
    ),
  );
  expect(container.querySelector('.sm-inbox-preview-title')?.textContent).toBe('申请人 · 主管审批');
  expect(container.querySelector('.sm-inbox-preview-summary')?.textContent).toBe(
    'QD001（现为 QD002）',
  );
  expect(container.querySelector('time')?.textContent).toBe('2026-10-01 12:00');
});

it('无组织会话打开预览、任务和旧通知时不请求组织接口，不沿用原任务缓存', async () => {
  const mine = vi
    .spyOn(runtimeApi, 'mine')
    .mockResolvedValue({ records: [], total: 0, pageNum: 1, pageSize: 10 });
  useUserStore.getState().setUserInfo(account);
  client.setQueryData([...runtimeKeys.mine('TODO'), 'preview'], {
    records: [{ id: '10', number: 'old-number' }],
  });
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <TaskPreview active />
        <TaskCenter active />
      </QueryClientProvider>,
    ),
  );
  expect(mine).not.toHaveBeenCalled();
  expect(container.textContent).not.toContain('old-number');
  expect(container.textContent).toContain('暂无可用的任职组织');
  await renderView({ actionPayload: 'task-1' });
  expect(runtimeApi.personalDetail).not.toHaveBeenCalled();
  expect(container.textContent).toContain('暂无可用的任职组织');
  expect(container.textContent).not.toContain('同意（自动审批）');
  await click('返回');
  expect(mocks.back).toHaveBeenCalled();
});

it('会话失去任职后只保留未提交的文字，不能继续办理', async () => {
  await mount({ tab: 'TODO', taskId: record.myTaskId! });
  await edit('意见草稿');
  await act(async () => useUserStore.getState().setUserInfo(account));
  expect(container.textContent).toContain('暂无可用的任职组织');
  expect(container.textContent).not.toContain('同意（自动审批）');
  expect(button('同意')).toBeUndefined();
  expect(container.querySelector('textarea')?.value).toBe('意见草稿');
});
