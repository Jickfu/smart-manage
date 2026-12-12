// @vitest-environment jsdom
import { act, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { downloadFileArtifact } from '@/domain/common/fileArtifactApi';
import { userApi } from './api';
import UserImportModal from './UserImportModal';

const confirmOperation = vi.hoisted(() => vi.fn());
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => confirmOperation,
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ success: vi.fn(), warning: vi.fn(), fromError: vi.fn() }),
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
vi.mock('@/domain/common/dataExchange/DataImportModal', () => ({
  default: ({
    onFileChange,
    onSubmit,
  }: {
    onFileChange: (file: File) => void;
    onSubmit: () => void;
  }) => (
    <>
      <button onClick={() => onFileChange(new File([], 'users.xlsx'))}>选择文件</button>
      <button onClick={onSubmit}>开始导入</button>
    </>
  ),
}));

const credential = { id: '1', originalName: '初始密码-第2行.xlsx', expiresAt: '' };
const second = { id: '2', originalName: '初始密码-第3行.xlsx', expiresAt: '' };
const onCancel = vi.fn();
const onImported = vi.fn().mockResolvedValue(undefined);
let root: Root;
let container: HTMLDivElement;

beforeEach(async () => {
  installJsdomBrowserStubs();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  await act(async () =>
    root.render(<UserImportModal open onCancel={onCancel} onImported={onImported} />),
  );
  await click('选择文件');
});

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

it('错误报告生成失败时仍下载一次性凭据，展示已提交数量和逐行错误', async () => {
  vi.spyOn(userApi, 'importUsers').mockResolvedValue({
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
