// @vitest-environment jsdom
import { act, createRef, useImperativeHandle } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClientProvider, QueryClient } from '@tanstack/react-query';
import { afterEach, beforeEach, it, expect, vi } from 'vitest';
import EditPage from '@/domain/common/page/edit/EditPage';
import { ApiError } from '@/api/ApiError';
import { emailApi } from './api';
import { useEmailReceipt } from './useEmailReceipt';
import EmailAccountEditPage from './EmailAccountEditPage';
import EmailComposePage from './EmailComposePage';
import { emailRecordQueryKeys } from './queryKeys';

const feedback = vi.hoisted(() => ({ success: vi.fn(), warning: vi.fn(), fromError: vi.fn() }));
const openList = vi.hoisted(() => vi.fn());
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => feedback,
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => async () => true,
}));
vi.mock('@/domain/common/page/edit/useEditSavePostCommit', () => ({
  useEditSavePostCommit: () => ({ afterSave: vi.fn(), exit: vi.fn() }),
}));
vi.mock('@/domain/common/page/edit/EditPage', () => ({ default: vi.fn(() => null) }));
vi.mock('@/domain/common/page/edit/EditFormFields', () => ({ EditFormFields: vi.fn() }));
vi.mock('@/domain/sys/base/user/refSelector/useUserRefSelector', () => ({
  useUserRefSelector: () => ({}),
}));
vi.mock('./refSelector/useEmailAccountRefSelector', () => ({
  useEmailAccountRefSelector: () => ({}),
}));
vi.mock('../home/useMessageNavigation', () => ({ useMessageNavigation: () => () => openList }));
vi.mock('./api', () => ({
  emailApi: { retry: vi.fn(), accountSave: vi.fn(), send: vi.fn(), receipt: vi.fn() },
}));

const props = {
  appNumber: 'message',
  tabKey: 'message',
  componentKey: 'test',
  title: '测试',
  active: true,
};
let client: QueryClient;
let root: ReturnType<typeof createRoot>;
const page = () => vi.mocked(EditPage).mock.lastCall![0];
function Preview({ account = false }: { account?: boolean }) {
  return (
    <QueryClientProvider client={client}>
      {account ? <EmailAccountEditPage {...props} /> : <EmailComposePage {...props} />}
    </QueryClientProvider>
  );
}
beforeEach(() => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  client = new QueryClient();
  root = createRoot(document.createElement('div'));
  sessionStorage.clear();
});
afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  sessionStorage.clear();
  vi.clearAllMocks();
  vi.unstubAllGlobals();
});

it('账号保存成功、失败和离开编辑页后均不将凭据留作 Mutation 参数', async () => {
  const sample = crypto.randomUUID();
  vi.mocked(emailApi.accountSave)
    .mockResolvedValueOnce('12')
    .mockRejectedValueOnce(new ApiError({ source: 'NETWORK', message: '请求中断' }));
  await act(async () => root.render(<Preview account />));
  const save = () => page().onSave!({ password: sample });
  await act(async () => {
    await save();
  });
  expect(emailApi.accountSave).toHaveBeenCalledWith(expect.objectContaining({ password: sample }));
  await act(async () => {
    await expect(save()).rejects.toThrow('请求中断');
  });
  await act(async () => root.render(null));
  expect(client.getMutationCache().getAll()).toHaveLength(2);
  for (const entry of client.getMutationCache().getAll()) {
    expect(entry.state.variables).toBeUndefined();
    expect(JSON.stringify(entry.state)).not.toContain(sample);
  }
});

it('发送超时后继续使用同一请求，明确再次发送才更换标识，禁止跨组重复用户', async () => {
  const input = { toUsers: [{ id: '11' }], subject: '标题', htmlBody: '不应进入缓存的测试正文' };
  const save = (values: Record<string, unknown>) =>
    act(async () => {
      await page().onSave!(values);
    });
  vi.mocked(emailApi.send)
    .mockRejectedValueOnce(new ApiError({ source: 'TIMEOUT', message: '超时' }))
    .mockResolvedValueOnce('12')
    .mockResolvedValueOnce('13');
  await act(async () => root.render(<Preview />));
  await save({ ...input, bccUsers: input.toUsers });
  expect(emailApi.send).not.toHaveBeenCalled();
  const listKey = emailRecordQueryKeys.list({});
  client.setQueryData(listKey, []);
  await save(input);
  expect(page().notice?.type).toBe('warning');
  expect(JSON.stringify(sessionStorage)).not.toContain(input.htmlBody);
  await act(async () => root.render(null));
  await act(async () => root.render(<Preview />));
  expect(page().saveLabel).toBe('按原请求重试');
  await save(input);
  expect(client.getQueryState(listKey)?.isInvalidated).toBe(true);
  expect(page().notice?.type).toBe('success');
  expect(sessionStorage.length).toBe(0);
  await save(input);
  const ids = vi
    .mocked(emailApi.send)
    .mock.calls.map(([body]) => (body as { requestId: string }).requestId);
  expect(ids[0]).toBeTruthy();
  expect(ids[0]).toBe(ids[1]);
  expect(ids[1]).not.toBe(ids[2]);
  for (const entry of client.getMutationCache().getAll())
    expect(JSON.stringify(entry.state)).not.toContain(input.htmlBody);
});

it('未知结果重开页面后禁止用同一请求发送变更过的收件人或正文，原内容可继续重试', async () => {
  const input = { toUsers: [{ id: '119994059832111' }], subject: '原主题', htmlBody: '原始正文' };
  const save = (values: Record<string, unknown>) =>
    act(async () => {
      await page().onSave!(values);
    });
  vi.mocked(emailApi.send)
    .mockRejectedValueOnce(new ApiError({ source: 'TIMEOUT', message: '超时' }))
    .mockResolvedValue('100');
  await act(async () => root.render(<Preview />));
  await save(input);
  const stored = JSON.stringify(sessionStorage);
  expect(stored).not.toContain(input.htmlBody);
  expect(stored).not.toContain(input.toUsers[0]!.id);
  await act(async () => root.render(null));
  await act(async () => root.render(<Preview />));
  await save({ ...input, toUsers: [{ id: '2233' }] });
  await save({ ...input, htmlBody: '新正文' });
  expect(emailApi.send).toHaveBeenCalledTimes(1);
  expect(JSON.stringify(sessionStorage)).toBe(stored);
  expect(page().notice?.type).toBe('warning');
  await save(input);
  expect(emailApi.send).toHaveBeenCalledTimes(2);
  expect(vi.mocked(emailApi.send).mock.calls[0]).toEqual(vi.mocked(emailApi.send).mock.calls[1]);
  expect(page().notice?.type).toBe('success');
});

it('重定位列表后，上一页面的迟到重发响应不清除下一次请求', async () => {
  const handle = createRef<ReturnType<typeof useEmailReceipt>>();
  function RetryCommand() {
    const command = useEmailReceipt('retry');
    useImperativeHandle(handle, () => command);
    return null;
  }
  const visit = (revision: string) =>
    act(async () =>
      root.render(
        <QueryClientProvider client={client}>
          <RetryCommand key={revision} />
        </QueryClientProvider>,
      ),
    );
  let resolveFirst!: (id: string) => void;
  const delayed = new Promise<string>((resolve) => {
    resolveFirst = resolve;
  });
  vi.mocked(emailApi.retry)
    .mockReturnValueOnce(delayed)
    .mockResolvedValueOnce('101')
    .mockRejectedValueOnce(new Error('模拟中断'));
  await visit('first');
  let waiting: Promise<boolean>;
  await act(async () => {
    waiting = handle.current!.submit('100');
    await Promise.resolve();
  });
  await visit('second');
  await act(async () => {
    await handle.current!.submit('100');
  });
  await act(async () => {
    await handle.current!.submit('200');
  });
  await act(async () => {
    resolveFirst('101');
    await waiting;
  });
  await visit('third');
  expect(handle.current!.pending?.sourceTaskId).toBe('200');
  expect(vi.mocked(emailApi.retry).mock.calls[0]?.[1]).toBe(
    vi.mocked(emailApi.retry).mock.calls[1]?.[1],
  );
});

it('通用服务端错误保留请求标识，后续参数拒绝不覆盖未知结果', async () => {
  vi.mocked(emailApi.send)
    .mockRejectedValueOnce(
      new ApiError({ source: 'API', httpStatus: 200, apiCode: 100500, message: '服务异常' }),
    )
    .mockRejectedValueOnce(
      new ApiError({ source: 'API', httpStatus: 200, apiCode: 100422, message: '参数有误' }),
    );
  await act(async () => root.render(<Preview />));
  for (const attempt of [1, 2]) {
    await act(async () => {
      await page().onSave!({ toUsers: [{ id: '1' }], subject: '主题', htmlBody: '正文' });
    });
    expect(vi.mocked(emailApi.send)).toHaveBeenCalledTimes(attempt);
    expect(page().notice?.type).toBe('warning');
  }
  expect(vi.mocked(emailApi.send).mock.calls[0]).toEqual(vi.mocked(emailApi.send).mock.calls[1]);
});
