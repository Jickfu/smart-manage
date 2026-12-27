// @vitest-environment jsdom
import { act, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { downloadFileArtifact } from '@/domain/common/fileArtifactApi';
import { ApiError } from '@/api/ApiError';
import { userApi } from './api';
import UserImportModal from './UserImportModal';

const confirmOperation = vi.hoisted(() => vi.fn());
const feedback = vi.hoisted(() => ({ success: vi.fn(), warning: vi.fn(), fromError: vi.fn() }));
vi.mock('@/stores/user', () => ({ useUserStore: () => '101' }));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => confirmOperation,
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => feedback,
}));
vi.mock('@/domain/common/fileArtifactApi', () => ({ downloadFileArtifact: vi.fn() }));
vi.mock('@/domain/common/component/AppModal', () => ({
  default: ({ children, footer }: { children: ReactNode; footer: ReactNode }) => (
    <>
      {children}
      {footer}
    </>
  ),
}));

const credential = { id: '1', originalName: '初始密码-第2行.xlsx', expiresAt: '' };
const second = { id: '2', originalName: '初始密码-第3行.xlsx', expiresAt: '' };
const onCancel = vi.fn();
const onImported = vi.fn().mockResolvedValue(undefined);
const otherId = '8d4f5630-957c-41b7-adc8-5cae73943235';
const otherKey = 'sm:user-import:101:' + otherId;
let root: Root;
let container: HTMLDivElement;

async function renderModal(open: boolean) {
  await act(async () =>
    root.render(<UserImportModal open={open} onCancel={onCancel} onImported={onImported} />),
  );
}

beforeEach(async () => {
  installJsdomBrowserStubs();
  localStorage.clear();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  await renderModal(true);
  await selectFile(new File(['test'], 'users.xlsx'));
});

async function selectFile(file: File) {
  const input = container.querySelector<HTMLInputElement>('input[type="file"]')!;
  Object.defineProperty(input, 'files', { configurable: true, value: [file] });
  await act(async () => {
    input.dispatchEvent(new Event('change', { bubbles: true }));
  });
}

async function click(label: string) {
  const button = [...container.querySelectorAll('button')].find(
    (item) => item.textContent?.replace(/\s/g, '') === label,
  );
  await act(async () => button!.click());
}

afterEach(async () => {
  await act(async () => root.unmount());
  container.remove();
  vi.restoreAllMocks();
  vi.clearAllMocks();
  vi.unstubAllGlobals();
});

it.each([
  ['empty.xlsx', 0],
  ['too-large.xlsx', 20 * 1024 * 1024 + 1],
  ['wrong.xls', 1],
] as const)('选择无效文件 %s 后不误提交上一个文件，不登记回执', async (name, size) => {
  const submit = vi.spyOn(userApi, 'importUsers').mockRejectedValue(new Error('不应触发上传'));
  const file = new File(['test'], name);
  Object.defineProperty(file, 'size', { value: size });
  await selectFile(file);
  expect(feedback.warning).toHaveBeenCalledOnce();
  await click('开始导入');
  expect(submit).not.toHaveBeenCalled();
  expect(localStorage.length).toBe(0);
});

it.each([100401, 100403, 100413, 100419, 100422])(
  '首次提交被明确拒绝 %i 后不查询不存在的回执',
  async (apiCode) => {
    vi.spyOn(userApi, 'importUsers').mockRejectedValueOnce(
      new ApiError({ source: 'API', apiCode, message: '未受理' }),
    );
    await click('开始导入');
    expect(localStorage.length).toBe(0);
    expect(container.textContent).toContain('开始导入');
    expect(container.textContent).not.toContain('查询导入结果');
  },
);

it('原请求状态未知时重试被拒绝仍保留原请求号', async () => {
  const submit = vi
    .spyOn(userApi, 'importUsers')
    .mockRejectedValueOnce(new Error('断网'))
    .mockRejectedValueOnce(new ApiError({ source: 'API', apiCode: 100419, message: '未受理' }));
  vi.spyOn(userApi, 'importResult').mockRejectedValueOnce(
    new ApiError({ source: 'API', apiCode: 100404, message: '未找到回执' }),
  );
  await click('开始导入');
  await click('查询导入结果');
  await click('重试原请求');
  const id = submit.mock.calls[0]![0];
  expect(localStorage.key(0)).toContain(id);
  expect(container.textContent).toContain(id);
  expect(container.textContent).not.toContain('开始导入');
});

it('错误报告生成失败时仍下载一次性凭据，展示已提交数量和逐行错误', async () => {
  vi.spyOn(userApi, 'importUsers').mockResolvedValue({
    pending: false,
    committedRows: ['第2行'],
    total: 2,
    success: 1,
    failed: 1,
    credentialFiles: [credential],
    warnings: ['错误报告生成失败'],
    errors: ['第 3 行：性别无效'],
  });
  await click('开始导入');
  expect(downloadFileArtifact).toHaveBeenCalledWith(credential);
  expect(container.textContent).toContain('成功 1，失败 1');
  expect(container.textContent).toContain('错误报告生成失败');
  expect(container.textContent).toContain('第 3 行：性别无效');
  expect(container.textContent).not.toContain('开始导入');
  expect(onImported).toHaveBeenCalledOnce();
});

it('单个制品失败不阻断后续文件，重试时不重复导入或消费已下载的一次性凭据', async () => {
  vi.spyOn(userApi, 'importUsers').mockResolvedValue({
    pending: false,
    committedRows: ['第2行'],
    total: 2,
    success: 2,
    failed: 0,
    credentialFiles: [credential, second],
    warnings: [],
    errors: [],
  });
  vi.mocked(downloadFileArtifact).mockRejectedValueOnce(new Error('offline'));
  await click('开始导入');
  expect(downloadFileArtifact).toHaveBeenNthCalledWith(2, second);
  expect(container.textContent).toContain(credential.originalName);
  await click('关闭');
  expect(confirmOperation).toHaveBeenCalledWith(
    expect.objectContaining({ type: 'destructive', confirmText: '放弃下载' }),
  );
  expect(onCancel).not.toHaveBeenCalled();
  await click('重试下载');
  expect(downloadFileArtifact).toHaveBeenNthCalledWith(3, credential);
  expect(downloadFileArtifact).toHaveBeenCalledTimes(3);
  expect(userApi.importUsers).toHaveBeenCalledOnce();
  expect(onImported).toHaveBeenCalledOnce();
  expect(container.textContent).not.toContain('重试下载');
  await click('关闭');
  expect(confirmOperation).toHaveBeenCalledOnce();
  expect(onCancel).toHaveBeenCalledOnce();
});

it('丢失响应后只查询原标识，处理中不消费制品，完成后只下载未领取文件', async () => {
  const submit = vi.spyOn(userApi, 'importUsers').mockRejectedValue(new Error('timeout'));
  const partial = {
    pending: true,
    committedRows: ['第2行'],
    total: 2,
    success: 1,
    failed: 0,
    credentialFiles: [credential],
    warnings: [],
    errors: [],
  };
  const query = vi
    .spyOn(userApi, 'importResult')
    .mockResolvedValueOnce(partial)
    .mockResolvedValueOnce({ ...partial, pending: false, success: 2, credentialFiles: [second] });
  await click('开始导入');
  const requestId = submit.mock.calls[0]![0];
  expect(container.textContent).toContain(requestId);
  expect(container.textContent).not.toContain('开始导入');
  await click('查询导入结果');
  expect(query).toHaveBeenCalledWith(requestId);
  expect(container.textContent).toContain('已提交 1 / 2');
  expect(downloadFileArtifact).not.toHaveBeenCalled();
  await click('查询导入结果');
  expect(downloadFileArtifact).toHaveBeenCalledExactlyOnceWith(second);
  expect(submit).toHaveBeenCalledOnce();
  expect(onImported).toHaveBeenCalledOnce();
  await click('关闭');
  expect(localStorage.length).toBe(0);
});

it('未送达时允许用原请求号与原文件重试，不产生新命令', async () => {
  const submit = vi
    .spyOn(userApi, 'importUsers')
    .mockRejectedValueOnce(new Error('offline'))
    .mockResolvedValueOnce({
      pending: false,
      committedRows: ['第2行'],
      total: 1,
      success: 1,
      failed: 0,
      errors: [],
      warnings: [],
      credentialFiles: [],
    });
  vi.spyOn(userApi, 'importResult').mockRejectedValue(
    new ApiError({ source: 'API', apiCode: 100404, message: '未找到回执' }),
  );
  localStorage.setItem(otherKey, '1');
  await click('开始导入');
  await click('稍后查询');
  await renderModal(false);
  await renderModal(true);
  expect(container.textContent).toContain(submit.mock.calls[0]![0]);
  await click('查询导入结果');
  await click('重试原请求');
  expect(submit.mock.calls[1]).toEqual(submit.mock.calls[0]);
  expect(submit.mock.calls[1]![1]).toBe(submit.mock.calls[0]![1]);
  await click('关闭');
  expect(localStorage.length).toBe(1);
  expect(localStorage.getItem(otherKey)).toBe('1');
});

it('列表持续挂载时重开同步其他窗口的请求，不将本窗口选过的文件用于重试', async () => {
  const query = vi
    .spyOn(userApi, 'importResult')
    .mockRejectedValue(new ApiError({ source: 'API', apiCode: 100404, message: '未找到回执' }));
  await renderModal(false);
  localStorage.setItem(otherKey, '1');
  await renderModal(true);
  expect(container.textContent).toContain(otherId);
  await click('查询导入结果');
  expect(query).toHaveBeenCalledWith(otherId);
  expect(container.textContent).not.toContain('重试原请求');
  await click('稍后查询');
  await renderModal(false);
  localStorage.removeItem(otherKey);
  await renderModal(true);
  expect(container.textContent).toContain('开始导入');
});

it('页面重新挂载后可查原请求，无回执时可确认结束，保留其他窗口的请求', async () => {
  const submit = vi.spyOn(userApi, 'importUsers').mockRejectedValueOnce(new Error('offline'));
  const query = vi
    .spyOn(userApi, 'importResult')
    .mockRejectedValueOnce(new ApiError({ source: 'API', apiCode: 100404, message: '未找到回执' }));
  await click('开始导入');
  const requestId = submit.mock.calls[0]![0];
  expect(localStorage.key(0)).toContain(requestId);
  await click('稍后查询');
  await act(async () => root.unmount());
  root = createRoot(container);
  await renderModal(true);
  expect(container.textContent).toContain(requestId);
  localStorage.setItem(otherKey, '1');
  await click('查询导入结果');
  expect(query).toHaveBeenCalledWith(requestId);
  expect(container.textContent).not.toContain('重试原请求');
  await click('结束核对');
  await act(async () => confirmOperation.mock.calls[0]![0].onConfirm());
  expect(localStorage.length).toBe(1);
  expect(localStorage.getItem(otherKey)).toBe('1');
  expect(submit).toHaveBeenCalledOnce();
});
