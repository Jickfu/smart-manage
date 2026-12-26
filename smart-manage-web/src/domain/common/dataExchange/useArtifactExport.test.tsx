// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { expect, it, vi } from 'vitest';
import { downloadFileArtifact } from '@/domain/common/fileArtifactApi';
import { useArtifactExport } from './useArtifactExport';

const feedback = vi.hoisted(() => ({
  success: vi.fn(),
  error: vi.fn(),
  warning: vi.fn(),
  fromError: vi.fn(),
}));
vi.mock('@/domain/common/fileArtifactApi', () => ({ downloadFileArtifact: vi.fn() }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => feedback,
}));

it.each(['重试下载', '另行导出'])('下载失败后%s，不混用文件或重复生成', async (action) => {
  vi.clearAllMocks();
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  const client = new QueryClient();
  const container = document.createElement('div');
  const root = createRoot(container);
  const artifact = { id: '42', originalName: 'test.xlsx', expiresAt: '2027-01-01 12:00:00' };
  const generate = vi.fn(async () => artifact);
  vi.mocked(downloadFileArtifact)
    .mockRejectedValueOnce(new Error('不可直出'))
    .mockResolvedValue(undefined);
  function ExportButton() {
    const command = useArtifactExport(generate, '导出完成');
    return (
      <>
        <button disabled={command.isPending} onClick={() => command.mutate(undefined)}>
          导出
        </button>
        {command.retryDownload && (
          <button disabled={command.isPending} onClick={command.retryDownload}>
            重试下载
          </button>
        )}
      </>
    );
  }
  const click = (label: string) =>
    act(async () =>
      [...container.querySelectorAll('button')]
        .find((button) => button.textContent === label)!
        .click(),
    );
  try {
    await act(async () =>
      root.render(
        <QueryClientProvider client={client}>
          <ExportButton />
        </QueryClientProvider>,
      ),
    );
    await click('导出');
    await vi.waitFor(() => expect(container.textContent).toContain('重试下载'));
    expect(feedback.error).toHaveBeenCalledWith(expect.stringContaining('下载失败'));
    expect(feedback.error).not.toHaveBeenCalledWith(expect.stringContaining('不可直出'));
    expect(feedback.warning).not.toHaveBeenCalled();
    expect(feedback.success).not.toHaveBeenCalled();
    if (action === '另行导出') {
      generate.mockRejectedValueOnce(new Error('生成失败'));
      await click('导出');
      await vi.waitFor(() => expect(container.textContent).toBe('导出'));
      expect(feedback.fromError).toHaveBeenCalledOnce();
      expect(downloadFileArtifact).toHaveBeenCalledOnce();
      return;
    }
    await click('重试下载');
    await vi.waitFor(() => expect(feedback.success).toHaveBeenCalledExactlyOnceWith('导出完成'));
    expect(generate).toHaveBeenCalledOnce();
    expect(downloadFileArtifact).toHaveBeenCalledTimes(2);
    expect(downloadFileArtifact).toHaveBeenLastCalledWith(artifact, expect.anything());
  } finally {
    await act(async () => root.unmount());
    client.clear();
    vi.unstubAllGlobals();
  }
});
