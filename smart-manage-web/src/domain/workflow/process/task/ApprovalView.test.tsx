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
import ApprovalView from './ApprovalView';

const mocks = vi.hoisted(() => ({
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
vi.mock('@/domain/common/registry/DomainView', () => ({
  DomainView: ({
    sidePanel,
    headerActions,
    resourceId,
    context,
    viewKey,
  }: DomainViewProps & { viewKey: string }) => (
    <article>
      <h2>
        {viewKey} {resourceId} {context?.businessId}
      </h2>
      {headerActions?.map((action) => (
        <button type="button" key={action.key} onClick={action.onClick} disabled={action.disabled}>
          {action.label}
        </button>
      ))}
      {sidePanel}
    </article>
  ),
}));
vi.mock('@/api/request', () => ({ default: { post: vi.fn() } }));
let client: QueryClient;
let container: HTMLDivElement;
let root: Root;
let record: InstanceDetail;
beforeEach(() => {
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
  container.remove();
  vi.restoreAllMocks();
});
async function mount(context?: Record<string, string>) {
  client.setQueryData(runtimeKeys.personalDetail('100'), record);
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true }}>
          <ApprovalView
            resourceId="100"
            active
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
const button = (label: string) =>
  [...container.querySelectorAll('button')].find(
    (element) => element.textContent?.replace(/\s/g, '') === label,
  );
async function click(label: string) {
  const target = button(label);
  expect(target).toBeDefined();
  await act(async () => target!.click());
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
it('撤回后刷新失败时不能继续办理旧的人工任务', async () => {
  record.canWithdraw = true;
  record.tasks[0]!.nodeType = 'manual';
  vi.spyOn(runtimeApi, 'withdraw').mockResolvedValue();
  vi.mocked(runtimeApi.personalDetail).mockRejectedValue(new Error('刷新失败'));
  await mount();
  await edit('办理说明');
  await click('撤回');
  expect(mocks.confirm).toHaveBeenCalledWith(
    expect.objectContaining({ description: expect.stringContaining('未提交的内容将丢失') }),
  );
  expect(button('完成')).toBeUndefined();
  expect(button('撤回')).toBeUndefined();
  expect(container.querySelector('textarea')).toBeNull();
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
it('申请人收到的进度通知不会打开其他待办的办理操作', async () => {
  await mount({ actionPayload: '' });
  expect(button('同意')).toBeUndefined();
});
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
