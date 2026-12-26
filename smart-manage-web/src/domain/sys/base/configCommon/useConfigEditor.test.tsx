// @vitest-environment jsdom
import { act, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { useUserStore } from '@/stores/user';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import AttachmentConfigPage from '../attachmentConfig/AttachmentConfigPage';
import { attachmentConfigApi } from '../attachmentConfig/api';
import { attachmentConfigAccess } from '../attachmentConfig/permissions';
import FileConfigPage from '../fileConfig/FileConfigPage';
import { fileConfigApi } from '../fileConfig/api';
import { fileConfigAccess } from '../fileConfig/permissions';

const feedback = vi.hoisted(() => ({
  success: vi.fn(),
  info: vi.fn(),
  warning: vi.fn(),
  fromError: vi.fn(),
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => feedback,
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));
vi.mock('../fileConfig/api', () => ({ fileConfigApi: { singleton: vi.fn(), save: vi.fn() } }));
vi.mock('../attachmentConfig/api', () => ({
  attachmentConfigApi: { singleton: vi.fn(), save: vi.fn() },
}));

const props = {
  appNumber: 'base',
  title: '配置',
  tabKey: 'config',
  componentKey: 'config',
  active: true,
};
let client: QueryClient;
let container: HTMLDivElement;
let root: Root;
beforeEach(() => {
  vi.resetAllMocks();
  installJsdomBrowserStubs();
  useUserStore.getState().setUserInfo({
    id: '1',
    username: 'administrator',
    administrator: true,
    name: '测试用户',
    avatar: '',
    assignments: [],
    themeColor: '',
  });
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
});
afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  useUserStore.getState().clearUser();
  container.remove();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});
async function mount(page: ReactNode, prefix: string) {
  client.setQueryData(['current-user-permissions', prefix], ['*']);
  await act(async () =>
    root.render(
      <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
        <QueryClientProvider client={client}>{page}</QueryClientProvider>
      </ConfigProvider>,
    ),
  );
}
function button(label: string) {
  return [...container.querySelectorAll('button')].find(
    (item) => item.textContent?.replace(/\s/g, '') === label,
  )!;
}

it('存储配置保留输入和原版本，保存成功后刷新失败只重试读取', async () => {
  const key = ['sys', 'file-config', 'singleton'];
  const initial = {
    id: '1',
    version: 1,
    storageType: 'LOCAL' as const,
    locationLocked: false,
    localDir: '/original',
    ftpPasswordConfigured: false,
    s3SecretKeyConfigured: false,
  };
  client.setQueryData(key, initial);
  vi.mocked(fileConfigApi.save).mockResolvedValue('1');
  vi.mocked(fileConfigApi.singleton)
    .mockRejectedValueOnce(new Error('详情加载失败'))
    .mockResolvedValueOnce({ ...initial, version: 2, localDir: '/saved' });
  await mount(<FileConfigPage {...props} />, fileConfigAccess.prefix);
  const directory = () => container.querySelector<HTMLInputElement>('#localDir')!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
      directory(),
      '/draft',
    );
    directory().dispatchEvent(new Event('input', { bubbles: true }));
  });
  await act(async () => {
    client.setQueryData(key, { ...initial, version: 2, localDir: '/other' });
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(directory().value).toBe('/draft');
  expect(container.textContent).toContain('配置已发生变化');
  await act(async () => button('保存').click());
  await vi.waitFor(() => expect(button('重试')).toBeTruthy());
  expect(fileConfigApi.save).toHaveBeenCalledWith(
    expect.objectContaining({ version: 1, localDir: '/draft' }),
  );
  expect(feedback.warning).toHaveBeenCalledOnce();
  expect(feedback.success).not.toHaveBeenCalled();
  await act(async () => button('重试').click());
  await vi.waitFor(() => expect(directory().value).toBe('/saved'));
  expect(fileConfigApi.save).toHaveBeenCalledOnce();
});

it('附件配置在保存和回显期间冻结规则编辑，不能重复提交', async () => {
  const initial = {
    id: '1',
    version: 1,
    allowedExtensions: ['png'],
    allowedMimeTypes: ['image/png'],
    maxUploadBytes: '1048576',
    tempExpireHours: 24,
  };
  client.setQueryData(['sys', 'attachment-config', 'singleton'], initial);
  let finishRefresh!: (next: typeof initial) => void;
  const refresh = new Promise<typeof initial>((resolve) => {
    finishRefresh = resolve;
  });
  vi.mocked(attachmentConfigApi.save).mockResolvedValue('1');
  vi.mocked(attachmentConfigApi.singleton).mockReturnValue(refresh);
  await mount(<AttachmentConfigPage {...props} />, attachmentConfigAccess.prefix);
  await act(async () => {
    button('保存').click();
    button('保存').click();
  });
  expect(attachmentConfigApi.save).toHaveBeenCalledOnce();
  expect(button('新增').disabled).toBe(true);
  expect(container.querySelector<HTMLInputElement>('#tempExpireHours')!.disabled).toBe(true);
  await act(async () => finishRefresh({ ...initial, version: 2 }));
  await vi.waitFor(() => expect(button('新增').disabled).toBe(false));
});

it('仅查看附件配置时不能操作白名单，也不能修改上传限制', async () => {
  useUserStore.getState().clearUser();
  client.setQueryData(['sys', 'attachment-config', 'singleton'], {
    id: '1',
    version: 1,
    allowedExtensions: ['png'],
    allowedMimeTypes: ['image/png'],
    maxUploadBytes: '1048576',
    tempExpireHours: 24,
  });
  await mount(<AttachmentConfigPage {...props} />, attachmentConfigAccess.prefix);
  expect(button('保存')).toBeUndefined();
  expect(button('快捷添加')).toBeUndefined();
  expect(button('新增')).toBeUndefined();
  expect(container.querySelector<HTMLInputElement>('#tempExpireHours')!.disabled).toBe(true);
  expect(container.querySelector<HTMLInputElement>('#allowedExtensions_0')!.disabled).toBe(true);
});

it('单条内容合规但序列化后超长时阻止提交并展示原因', async () => {
  client.setQueryData(['sys', 'attachment-config', 'singleton'], {
    id: '1',
    version: 1,
    allowedExtensions: ['png'],
    allowedMimeTypes: Array.from({ length: 12 }, (_, index) => 'text/' + 'x'.repeat(170) + index),
    maxUploadBytes: '1048576',
    tempExpireHours: 24,
  });
  await mount(<AttachmentConfigPage {...props} />, attachmentConfigAccess.prefix);
  await act(async () => button('保存').click());
  expect(container.textContent).toContain('2000');
  expect(attachmentConfigApi.save).not.toHaveBeenCalled();
});

it.each(['', 'images', '/images'])(
  '有文件时按 FTP 根目录“%s”限制用户名并保留密码轮换',
  async (ftpDir) => {
    client.setQueryData(['sys', 'file-config', 'singleton'], {
      id: '1',
      version: 1,
      storageType: 'FTP',
      ftpDir,
      locationLocked: true,
      ftpHost: 'example.invalid',
      ftpPort: 21,
      ftpUsername: 'original',
      ftpPasswordConfigured: true,
    });
    await mount(<FileConfigPage {...props} />, fileConfigAccess.prefix);
    const username = container.querySelector<HTMLInputElement>('#ftpUsername')!;
    expect(username.disabled).toBe(ftpDir !== '/images');
    expect(container.querySelector<HTMLInputElement>('#ftpPassword')!.disabled).toBe(false);
    expect(button('保存').disabled).toBe(false);
    if (ftpDir === '/images') {
      await act(async () => {
        Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
          username,
          'new-account',
        );
        username.dispatchEvent(new Event('input', { bubbles: true }));
      });
      expect(container.textContent).toContain('原物理目录');
      expect(button('保存').disabled).toBe(false);
    }
  },
);

it('回显和保存半 MB 限制时保留原始字节数，清空后禁止提交', async () => {
  const initial = {
    id: '1',
    version: 1,
    maxUploadBytes: '524288',
    allowedExtensions: ['png'],
    allowedMimeTypes: ['image/png'],
    tempExpireHours: 24,
  };
  client.setQueryData(['sys', 'attachment-config', 'singleton'], initial);
  vi.mocked(attachmentConfigApi.save).mockResolvedValue('1');
  vi.mocked(attachmentConfigApi.singleton).mockResolvedValue({ ...initial, version: 2 });
  await mount(<AttachmentConfigPage {...props} />, attachmentConfigAccess.prefix);
  const field = container.querySelector<HTMLInputElement>('#maxUploadBytes')!;
  expect(field.value).toBe('0.5');
  await act(async () => button('保存').click());
  expect(vi.mocked(attachmentConfigApi.save).mock.calls[0]?.[0]).toEqual({
    ...initial,
    maxUploadBytes: 524288,
  });
  await vi.waitFor(() => expect(button('保存').disabled).toBe(false));
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(field, '');
    field.dispatchEvent(new Event('input', { bubbles: true }));
  });
  await act(async () => button('保存').click());
  expect(attachmentConfigApi.save).toHaveBeenCalledOnce();
  expect(container.textContent).toContain('请输入单文件大小上限');
});
