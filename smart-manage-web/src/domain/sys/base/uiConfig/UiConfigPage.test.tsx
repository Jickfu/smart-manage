// @vitest-environment jsdom
import { act } from 'react';
import { ConfigProvider } from 'antd';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { activeUiConfigQueryKey, getActiveUiConfig } from '@/api/uiConfig';
import { AuthenticatedWatermark } from '@/layouts/AuthenticatedWatermark';
import { useUserStore } from '@/stores/user';
import type { UserInfoVO } from '@/types/api';
import { uiConfigApi } from './api';
import { uiConfigAccess } from './permissions';
import UiConfigPage from './UiConfigPage';
import type { AttachmentVO, UiConfigDetail } from './types';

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
vi.mock('@/api/uiConfig', () => ({
  activeUiConfigQueryKey: ['sys', 'ui-config', 'active'],
  getActiveUiConfig: vi.fn(),
}));

const initial = {
  pageTitle: '页面',
  systemName: '系统',
  version: 1,
  watermarkEnabled: false,
  watermarkContent: '内部资料',
};
let client: QueryClient;
let container: HTMLDivElement;
let root: ReturnType<typeof createRoot>;
let save: HTMLButtonElement;

beforeEach(async () => {
  vi.clearAllMocks();
  installJsdomBrowserStubs();
  vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue(null);
  client = new QueryClient({
    defaultOptions: { queries: { staleTime: Infinity, retry: false } },
  });
  client.setQueryData(['sys', 'ui-config', 'singleton'], initial);
  client.setQueryData(activeUiConfigQueryKey, initial);
  client.setQueryData(['current-user-permissions', uiConfigAccess.prefix], ['*']);
  vi.mocked(getActiveUiConfig).mockResolvedValue(initial);
  useUserStore.getState().setUserInfo({ name: '员工' } as UserInfoVO);
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  await act(async () =>
    root.render(
      <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
        <QueryClientProvider client={client}>
          <AuthenticatedWatermark>
            <input aria-label="其他页签草稿" />
            <UiConfigPage appNumber="base" title="界面配置" tabKey="ui" componentKey="ui" active />
          </AuthenticatedWatermark>
        </QueryClientProvider>
      </ConfigProvider>,
    ),
  );
  save = [...container.querySelectorAll('button')].find(
    (button) => button.textContent?.replace(/\s/g, '') === '保存',
  )!;
});
afterEach(async () => {
  await act(async () => root.unmount());
  container.remove();
  client.clear();
  useUserStore.getState().clearUser();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

it('水印显隐保留工作台，活跃配置刷新失败也等待编辑快照回填', async () => {
  const draft = () =>
    container.querySelector<HTMLInputElement>('input[aria-label="其他页签草稿"]')!;
  draft().value = '待保存';
  const updated = { ...initial, version: 2, watermarkEnabled: true };
  vi.mocked(uiConfigApi.save).mockResolvedValue('saved');
  vi.mocked(uiConfigApi.singleton).mockResolvedValueOnce(updated);
  vi.mocked(getActiveUiConfig).mockResolvedValueOnce(updated);
  await act(async () =>
    container.querySelector<HTMLButtonElement>('button[role="switch"]')!.click(),
  );
  await act(async () => save.click());
  await vi.waitFor(() =>
    expect(container.querySelector('.sm-authenticated-watermark')).toBeTruthy(),
  );
  expect(draft().value).toBe('待保存');
  let resolveDetail!: (detail: UiConfigDetail) => void;
  vi.mocked(uiConfigApi.singleton).mockReturnValueOnce(
    new Promise((resolve) => {
      resolveDetail = resolve;
    }),
  );
  vi.mocked(getActiveUiConfig).mockRejectedValueOnce(new Error('活跃配置刷新失败'));
  await act(async () => save.click());
  expect(container.querySelector<HTMLInputElement>('#pageTitle')!.disabled).toBe(true);
  await act(async () => resolveDetail({ ...updated, version: 3 }));
  await vi.waitFor(() =>
    expect(container.querySelector<HTMLInputElement>('#pageTitle')!.disabled).toBe(false),
  );
  expect(feedback.warning).toHaveBeenCalledOnce();
  await act(async () => {
    client.setQueryData(activeUiConfigQueryKey, initial);
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(container.querySelector('.sm-authenticated-watermark')).toBeNull();
  expect(draft().value).toBe('待保存');
});

it('预览仅使用表单草稿和脱敏资料，查看权限不能上传、移除或修改配置', async () => {
  const preview = () => container.querySelector('aside[aria-label="界面预览"]')!;
  const title = container.querySelector<HTMLInputElement>('#pageTitle')!;
  expect(title.maxLength).toBe(200);
  expect(container.querySelector<HTMLInputElement>('#systemName')!.maxLength).toBe(200);
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
      title,
      '新标题',
    );
    title.dispatchEvent(new Event('input', { bubbles: true }));
  });
  expect(preview().textContent).toContain('新标题');
  expect(client.getQueryData(activeUiConfigQueryKey)).toEqual(initial);
  expect(uiConfigApi.save).not.toHaveBeenCalled();
  await act(async () => {
    useUserStore.getState().setUserInfo({ name: '员工', phone: '13812345678' } as UserInfoVO);
    client.setQueryData(
      ['current-user-permissions', uiConfigAccess.prefix],
      [uiConfigAccess.permissions.detail],
    );
  });
  await vi.waitFor(() => expect(title.disabled).toBe(true));
  expect(container.querySelector('input[type="file"]')).toBeNull();
  expect(save.isConnected).toBe(false);
});

it('预览水印使用工作台脱敏规则，未保存前不切换全局水印', async () => {
  await act(async () => {
    useUserStore.getState().setUserInfo({
      name: '员工',
      phone: '13812345678',
      email: 'staff@example.com',
    } as UserInfoVO);
    client.setQueryData(['sys', 'ui-config', 'singleton'], {
      ...initial,
      watermarkEnabled: true,
      watermarkShowPhone: true,
      watermarkShowEmail: true,
    });
  });
  const preview = container.querySelector('aside[aria-label="界面预览"]')!;
  await vi.waitFor(() => expect(preview.textContent).toContain('138****5678'));
  expect(preview.textContent).toContain('st***@example.com');
  expect(preview.textContent).not.toContain('13812345678');
  expect(preview.textContent).not.toContain('staff@example.com');
  expect(container.querySelector('.sm-authenticated-watermark')).toBeNull();
});

it('上传失败可重试，上传和保存互斥，保存结束前冻结输入', { timeout: 15000 }, async () => {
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
  expect(container.querySelector('img[alt="登录页宣传图"]')?.getAttribute('src')).toBe('blob:test');
  let finish!: (id: string) => void;
  vi.mocked(uiConfigApi.save).mockReturnValue(
    new Promise((resolve) => {
      finish = resolve;
    }),
  );
  vi.mocked(uiConfigApi.singleton).mockResolvedValue({
    ...initial,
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
  expect(container.querySelector<HTMLInputElement>('input[id="pageTitle"]')!.disabled).toBe(false);

  const remove = container.querySelector<HTMLButtonElement>(
    'button[title="Remove file"],button[title="删除文件"]',
  )!;
  await act(async () => remove.click());
  vi.mocked(uiConfigApi.save).mockResolvedValue('saved');
  vi.mocked(uiConfigApi.singleton).mockResolvedValue({ ...initial, version: 3 });
  await act(async () => save.click());
  expect(uiConfigApi.save).toHaveBeenLastCalledWith(
    expect.objectContaining({ version: 2, loginBannerAttachmentId: null }),
  );
});
