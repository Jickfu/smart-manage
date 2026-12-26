// @vitest-environment jsdom
import { act, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { runtimeApi } from './api';
import ManagementDialog from './ManagementDialog';
import type { FlowNotice } from './types';

const mocks = vi.hoisted(() => ({
  confirm: vi.fn(),
  close: vi.fn(),
  feedback: { success: vi.fn(), warning: vi.fn(), fromError: vi.fn() },
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => mocks.confirm,
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => mocks.feedback,
}));
vi.mock('@/domain/common/component/AppModal', () => ({
  default: ({ children, footer }: { children: ReactNode; footer: ReactNode }) => (
    <section>
      {children}
      {footer}
    </section>
  ),
}));
vi.mock('@/domain/sys/base/user/refSelector/useUserRefSelector', () => ({
  useUserRefSelector: vi.fn(),
}));
vi.mock('@/api/request', () => ({ default: { post: vi.fn() } }));
const notice: FlowNotice = {
  id: '833',
  instanceId: '811',
  businessType: 'demo.office.travel',
  businessId: '800',
  recipientId: '39',
  recipientName: '李明',
  taskId: '822',
  number: 'CC20261012',
  status: 'FAILED',
  attempts: 3,
  version: 4,
  createTime: '2026-10-12 08:00:00',
};
let root: Root;
let container: HTMLDivElement;
let client: QueryClient;
beforeEach(async () => {
  vi.clearAllMocks();
  installJsdomBrowserStubs();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  client = new QueryClient();
  vi.spyOn(runtimeApi, 'retryNotice').mockResolvedValue();
  vi.spyOn(runtimeApi, 'manage').mockResolvedValue();
  vi.spyOn(runtimeApi, 'complete').mockResolvedValue();
  mocks.confirm.mockImplementation(async ({ onConfirm }) => {
    await onConfirm();
    return true;
  });
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true }}>
          <ManagementDialog target={{ action: 'retry', record: notice }} onClose={mocks.close} />
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
});
afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  container.remove();
  vi.restoreAllMocks();
});
async function submit(reason: string) {
  const input = container.querySelector('textarea')!;
  const submitButton = container.querySelector('button.ant-btn-primary') as HTMLButtonElement;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value')!.set!.call(
      input,
      reason,
    );
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
  await act(async () => submitButton.click());
}
it('重试消息需填写原因并确认收件人，只发送消息记录和版本，不重新办理任务', async () => {
  await submit('   ');
  expect(mocks.confirm).not.toHaveBeenCalled();
  expect(runtimeApi.retryNotice).not.toHaveBeenCalled();
  await submit('  已检查收件人  ');
  expect(mocks.confirm).toHaveBeenCalledWith(
    expect.objectContaining({ description: expect.stringContaining('李明') }),
  );
  expect(runtimeApi.retryNotice).toHaveBeenCalledWith({
    id: '833',
    version: 4,
    reason: '已检查收件人',
  });
  expect(runtimeApi.manage).not.toHaveBeenCalled();
  expect(runtimeApi.complete).not.toHaveBeenCalled();
  expect(mocks.close).toHaveBeenCalledTimes(1);
});
it('取消二次确认后保留原因且不重试投递', async () => {
  mocks.confirm.mockResolvedValueOnce(false);
  await submit('待核实收件人');
  expect(mocks.confirm).toHaveBeenCalledTimes(1);
  expect(runtimeApi.retryNotice).not.toHaveBeenCalled();
  expect(mocks.close).not.toHaveBeenCalled();
  expect(container.querySelector('textarea')?.value).toBe('待核实收件人');
});
it('二次确认期间目标失效时不发送旧版本命令', async () => {
  mocks.confirm.mockImplementationOnce(() => new Promise(() => {}));
  await submit('已检查收件人');
  const confirm = mocks.confirm.mock.calls[0]![0];
  await act(async () => root.render(null));
  await act(async () => confirm.onConfirm());
  expect(runtimeApi.retryNotice).not.toHaveBeenCalled();
  expect(mocks.feedback.warning).toHaveBeenCalledWith('操作已失效，请重新核对记录。');
});
