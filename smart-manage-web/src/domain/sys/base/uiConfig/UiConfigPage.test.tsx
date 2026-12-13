// @vitest-environment jsdom
import { act } from 'react';
import { ConfigProvider } from 'antd';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { uiConfigApi } from './api';
import { uiConfigAccess } from './permissions';
import UiConfigPage from './UiConfigPage';
import type { AttachmentVO } from './types';

const feedback = vi.hoisted(() => ({ success: vi.fn(), fromError: vi.fn(), warning: vi.fn() }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => feedback,
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));
vi.mock('./api', () => ({
  uiConfigApi: { singleton: vi.fn(), save: vi.fn(), uploadImage: vi.fn() },
}));

it('上传失败可重试，上传和保存互斥，保存结束前冻结输入', { timeout: 15000 }, async () => {
  installJsdomBrowserStubs();
  const client = new QueryClient({ defaultOptions: { queries: { staleTime: Infinity } } });
  const detail = { pageTitle: '页面', systemName: '系统', version: 1 };
  client.setQueryData(['sys', 'ui-config', 'singleton'], detail);
  client.setQueryData(['current-user-permissions', uiConfigAccess.prefix], ['*']);
  const container = document.createElement('div');
  document.body.append(container);
  const root = createRoot(container);
  const createUrl = vi.fn(() => 'blob:test');
  vi.stubGlobal(
    'URL',
    class extends URL {
      static createObjectURL = createUrl;
      static revokeObjectURL = vi.fn();
    },
  );
  const selectFile = async () => {
    const input = container.querySelector<HTMLInputElement>('input[type="file"]')!;
    Object.defineProperty(input, 'files', {
      configurable: true,
      value: [new File(['png'], 'logo.png', { type: 'image/png' })],
    });
    await act(async () => {
      input.dispatchEvent(new Event('change', { bubbles: true }));
    });
  };
  try {
    await act(async () =>
      root.render(
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          <QueryClientProvider client={client}>
            <UiConfigPage appNumber="base" title="界面配置" tabKey="ui" componentKey="ui" active />
          </QueryClientProvider>
        </ConfigProvider>,
      ),
    );
    const save = [...container.querySelectorAll('button')].find(
      (button) => button.textContent?.replace(/\s/g, '') === '保存',
    )!;
    const title = [...container.querySelectorAll('input')].find((input) => input.value === '页面')!;
    vi.mocked(uiConfigApi.uploadImage).mockRejectedValueOnce(new Error('上传失败'));
    await selectFile();
    expect(feedback.fromError).toHaveBeenCalledTimes(1);
    expect(save.disabled).toBe(false);
    let upload!: (attachment: AttachmentVO) => void;
    vi.mocked(uiConfigApi.uploadImage).mockReturnValue(
      new Promise((resolve) => {
        upload = resolve;
      }),
    );
    await selectFile();
    expect(save.disabled).toBe(true);
    await act(async () => save.click());
    expect(uiConfigApi.save).not.toHaveBeenCalled();
    await act(async () =>
      upload({
        id: 'banner',
        isTemp: true,
        originalName: 'logo.png',
        url: '',
        uploadSessionId: 'session',
      }),
    );
    expect(createUrl).toHaveBeenCalledTimes(1);
    let finish!: (id: string) => void;
    vi.mocked(uiConfigApi.save).mockReturnValue(
      new Promise((resolve) => {
        finish = resolve;
      }),
    );
    vi.mocked(uiConfigApi.singleton).mockResolvedValue({
      ...detail,
      version: 2,
      loginBannerAttachmentId: 'banner',
    });
    await act(async () => save.click());
    expect(uiConfigApi.save).toHaveBeenCalledWith(
      expect.objectContaining({
        loginBannerAttachmentId: 'banner',
        attachmentUploadSessions: { banner: 'session' },
      }),
    );
    expect(title.disabled).toBe(true);
    expect(container.querySelector<HTMLInputElement>('input[type="file"]')!.disabled).toBe(true);
    await act(async () => finish('saved'));
    expect(feedback.success).toHaveBeenCalledOnce();
    expect(container.querySelector<HTMLInputElement>('input[id="pageTitle"]')!.disabled).toBe(
      false,
    );
  } finally {
    await act(async () => root.unmount());
    container.remove();
    client.clear();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  }
});
