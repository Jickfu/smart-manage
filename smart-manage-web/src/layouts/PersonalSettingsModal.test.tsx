// @vitest-environment jsdom
import { act, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import request from '@/api/request';
import type { UserInfoVO } from '@/types/api';
import PersonalSettingsModal from './PersonalSettingsModal';

const feedback = vi.hoisted(() => ({ success: vi.fn(), fromError: vi.fn() }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => feedback,
}));
vi.mock('@/domain/common/component/AppModal', () => ({
  default: ({
    open,
    children,
    footer,
  }: {
    open: boolean;
    children: ReactNode;
    footer: ReactNode;
  }) =>
    open ? (
      <div>
        {children}
        {footer}
      </div>
    ) : null,
}));
vi.mock('./CurrentLoginLogModal', () => ({ default: () => null }));
vi.mock('./CurrentOperateLogModal', () => ({ default: () => null }));
vi.mock('./PersonalCredentialModal', () => ({ default: () => null }));

const user: UserInfoVO = {
  id: '51',
  username: 'test-user',
  name: '张三',
  administrator: false,
  avatar: 'blob:avatar-100',
  avatarAttachmentId: '100',
  themeColor: '',
  assignments: [],
};
const onProfileSaved = vi.fn();
let root: Root;

beforeEach(async () => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  // jsdom 不支持表格测量滚动条时传入的伪元素参数。
  const styleOf = window.getComputedStyle.bind(window);
  vi.spyOn(window, 'getComputedStyle').mockImplementation((element) => styleOf(element));
  vi.stubGlobal('matchMedia', () => ({
    matches: false,
    addEventListener: vi.fn(),
    removeEventListener: vi.fn(),
  }));
  const container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  await act(async () => {
    root.render(
      <PersonalSettingsModal
        open
        userInfo={user}
        onClose={vi.fn()}
        onProfileSaved={onProfileSaved}
        onReauthenticationRequired={vi.fn()}
      />,
    );
  });
});

afterEach(async () => {
  await act(async () => root.unmount());
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  vi.clearAllMocks();
  document.body.innerHTML = '';
});

function buttonByName(name: string) {
  const button = [...document.querySelectorAll('button')].find(
    (element) => element.textContent?.replace(/\s/g, '') === name,
  );
  if (!button) throw new Error(`找不到按钮 ${name}`);
  return button;
}

it('任职信息刷新后展示新部门且保留姓名草稿', async () => {
  await act(async () => buttonByName('个人信息').click());
  const name = document.querySelector<HTMLInputElement>('.sm-personal-info-form input#name')!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
      name,
      '未保存姓名',
    );
    name.dispatchEvent(new Event('input', { bubbles: true }));
  });
  const assignment = {
    id: '1',
    org: { id: '10', number: 'FIN', name: '财务部' },
    orgNamePath: '总公司/财务部',
    isOrgLeader: false,
    isPrimary: true,
  };
  await act(async () => {
    root.render(
      <PersonalSettingsModal
        open
        userInfo={{ ...user, assignments: [assignment] }}
        onClose={vi.fn()}
        onProfileSaved={onProfileSaved}
        onReauthenticationRequired={vi.fn()}
      />,
    );
  });
  expect(document.querySelector<HTMLInputElement>('.sm-personal-info-form input#name')?.value).toBe(
    '未保存姓名',
  );
  const cells = [...document.querySelectorAll('.sm-personal-info-assignments td')].map(
    (cell) => cell.textContent,
  );
  expect(cells).toEqual(expect.arrayContaining(['财务部', '总公司/财务部']));
});

it('saves personal details without resubmitting an old avatar', async () => {
  const latest = { ...user, avatarAttachmentId: '101', avatar: 'blob:avatar-101' };
  const post = vi.spyOn(request, 'post').mockResolvedValue({ data: { data: latest } });
  await act(async () => buttonByName('个人信息').click());
  await act(async () => buttonByName('保存').click());

  expect(post).toHaveBeenCalledExactlyOnceWith('/sys/base/user/current/profile', {
    name: user.name,
    gender: undefined,
    birthday: undefined,
  });
  expect(onProfileSaved).toHaveBeenCalledWith(latest);
});

it('replaces only the displayed avatar with the newly uploaded attachment', async () => {
  const latest = { ...user, avatarAttachmentId: '101', avatar: 'blob:avatar-101' };
  const post = vi
    .spyOn(request, 'post')
    .mockResolvedValueOnce({ data: { data: { id: '101', uploadSessionId: 'session' } } })
    .mockResolvedValueOnce({ data: { data: latest } });
  const fileInput = document.querySelector<HTMLInputElement>('input[type=file]')!;
  Object.defineProperty(fileInput, 'files', {
    value: [new File(['image'], 'avatar.png', { type: 'image/png' })],
  });
  await act(async () => {
    fileInput.dispatchEvent(new Event('change', { bubbles: true }));
  });

  expect(post).toHaveBeenNthCalledWith(2, '/sys/base/user/current/avatar', {
    expectedAvatarAttachmentId: '100',
    avatarAttachmentId: '101',
    uploadSessionId: 'session',
  });
  expect(onProfileSaved).toHaveBeenCalledWith(latest);
});

it('keeps the displayed avatar when a stale clear command is rejected', async () => {
  const conflict = new Error('头像已变化，请刷新后重试');
  const post = vi.spyOn(request, 'post').mockRejectedValue(conflict);
  await act(async () => buttonByName('删除').click());

  expect(post).toHaveBeenCalledExactlyOnceWith('/sys/base/user/current/avatar', {
    expectedAvatarAttachmentId: '100',
  });
  expect(feedback.fromError).toHaveBeenCalledWith(conflict, '头像更新失败');
  expect(onProfileSaved).not.toHaveBeenCalled();
  expect(buttonByName('删除').disabled).toBe(false);
});

it('头像变更返回前不允许另开资料和凭据编辑，避免旧响应覆盖新资料', async () => {
  let rejectAvatar!: (error: Error) => void;
  vi.spyOn(request, 'post').mockReturnValueOnce(
    new Promise<never>((_resolve, reject) => {
      rejectAvatar = reject;
    }),
  );
  await act(async () => buttonByName('删除').click());
  const phone = document.querySelector<HTMLButtonElement>('button[aria-label="修改手机"]')!;
  expect(phone.disabled).toBe(true);
  expect(buttonByName('修改密码').disabled).toBe(true);
  expect(buttonByName('个人信息').disabled).toBe(true);
  await act(async () => rejectAvatar(new Error('头像变更失败')));
  expect(phone.disabled).toBe(false);
  expect(buttonByName('个人信息').disabled).toBe(false);
  expect(buttonByName('修改密码').disabled).toBe(false);
});
