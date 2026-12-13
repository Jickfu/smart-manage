// @vitest-environment jsdom
import { act, type ReactNode } from 'react';
import { createRoot } from 'react-dom/client';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import PersonalCredentialModal from './PersonalCredentialModal';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import request from '@/api/request';

const mocks = vi.hoisted(() => ({
  feedback: { success: vi.fn(), fromError: vi.fn() },
  getCurrentPasswordPublicKey: vi.fn(),
  verifyCurrentUserPassword: vi.fn(),
  doEncrypt: vi.fn(),
  bindCurrentEmail: vi.fn(),
  onReauthenticationRequired: vi.fn(),
  onProfileSaved: vi.fn(),
}));

vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => mocks.feedback,
}));
vi.mock('@/domain/common/component/AppModal', () => ({
  default: ({ children, footer }: { children: ReactNode; footer: ReactNode }) => (
    <div>
      {children}
      {footer}
    </div>
  ),
}));
vi.mock('sm-crypto', () => ({ sm2: { doEncrypt: mocks.doEncrypt } }));
vi.mock('@/api/user', () => ({
  getCurrentPasswordPublicKey: mocks.getCurrentPasswordPublicKey,
  verifyCurrentUserPassword: mocks.verifyCurrentUserPassword,
  updateCurrentUserContact: vi.fn(),
  updateCurrentUserPassword: vi.fn(),
  requestCurrentPasswordEmailCode: vi.fn(),
  updateCurrentUserPasswordByEmail: vi.fn(),
  requestCurrentEmailCode: vi.fn(),
  bindCurrentEmail: mocks.bindCurrentEmail,
}));

beforeEach(() => {
  vi.spyOn(request, 'get').mockResolvedValue({
    data: { data: { minLength: 15, maxLength: 64, complexityEnabled: false } },
  });
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  vi.stubGlobal('matchMedia', () => ({
    matches: false,
    addEventListener: vi.fn(),
    removeEventListener: vi.fn(),
  }));
  mocks.getCurrentPasswordPublicKey.mockResolvedValue('public-key');
  mocks.doEncrypt.mockReturnValue('encrypted-password');
});

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  vi.clearAllMocks();
  document.body.innerHTML = '';
});

async function renderCredentialModal(
  type: 'PASSWORD' | 'EMAIL' = 'PASSWORD',
  emailVerified = false,
) {
  const container = document.createElement('div');
  document.body.append(container);
  const root = createRoot(container);
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  queryClient.setQueryData(['password-policy'], {
    minLength: 15,
    maxLength: 64,
    complexityEnabled: false,
  });
  queryClient.setDefaultOptions({ queries: { retry: false, staleTime: Infinity } });
  await act(async () => {
    root.render(
      <QueryClientProvider client={queryClient}>
        <PersonalCredentialModal
          type={type}
          onClose={() => {}}
          onProfileSaved={mocks.onProfileSaved}
          onReauthenticationRequired={mocks.onReauthenticationRequired}
          emailPasswordAvailable={emailVerified}
        />
      </QueryClientProvider>,
    );
  });
  const passwordInput = container.querySelector('input[type="password"]') as HTMLInputElement;
  const valueSetter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')?.set;
  await act(async () => {
    valueSetter?.call(passwordInput, 'current-password');
    passwordInput.dispatchEvent(new Event('input', { bubbles: true }));
  });
  return { container, root };
}

async function clickButton(container: HTMLElement, label: string) {
  const nextButton = [...container.querySelectorAll('button')].find(
    (button) => button.textContent?.replace(/\s/g, '') === label,
  );
  await act(async () => {
    nextButton?.dispatchEvent(new MouseEvent('click', { bubbles: true }));
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
}

it('verifies the original password before entering the password change step', async () => {
  mocks.verifyCurrentUserPassword.mockResolvedValue(undefined);
  const { container, root } = await renderCredentialModal();
  try {
    await clickButton(container, '下一步');

    expect(mocks.getCurrentPasswordPublicKey).toHaveBeenCalledTimes(1);
    expect(mocks.doEncrypt).toHaveBeenCalledWith('current-password', 'public-key', 1);
    expect(mocks.verifyCurrentUserPassword).toHaveBeenCalledWith('encrypted-password');
    expect(container.querySelectorAll('form')[1]?.hidden).toBe(false);
  } finally {
    await act(async () => root.unmount());
  }
});

it('keeps the verification step and displays the server error when the password is wrong', async () => {
  const error = new Error('原密码错误');
  mocks.verifyCurrentUserPassword.mockRejectedValue(error);
  const { container, root } = await renderCredentialModal();
  try {
    await clickButton(container, '下一步');

    expect(container.querySelectorAll('form')[0]?.hidden).toBe(false);
    expect(container.querySelectorAll('form')[1]?.hidden).toBe(true);
    expect(mocks.feedback.fromError).toHaveBeenCalledWith(error, '验证失败');
  } finally {
    await act(async () => root.unmount());
  }
});

it.each([
  ['首次绑定', false],
  ['更换', true],
] as const)('%s邮箱成功后要求重新登录', async (_label, verified) => {
  const { container, root } = await renderCredentialModal('EMAIL', verified);
  const inputValue = async (selector: string, value: string) => {
    const input = container.querySelector<HTMLInputElement>(selector)!;
    await act(async () => {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, value);
      input.dispatchEvent(new Event('input', { bubbles: true }));
    });
  };
  try {
    await clickButton(container, '下一步');
    if (verified) {
      await inputValue('input[id="value"]', 'wrong@example.com');
      await clickButton(container, '发送验证码');
      await inputValue('input[autocomplete="one-time-code"]', '654321');
    }
    await inputValue('input[id="value"]', 'new@example.com');
    expect(container.querySelector('input[autocomplete="one-time-code"]')).toBeNull();
    await clickButton(container, '发送验证码');
    expect(mocks.onReauthenticationRequired).not.toHaveBeenCalled();
    expect(
      container.querySelector<HTMLInputElement>('input[autocomplete="one-time-code"]')!.value,
    ).toBe('');
    await inputValue('input[autocomplete="one-time-code"]', '123456');
    await clickButton(container, '确定');
    expect(mocks.bindCurrentEmail).toHaveBeenCalledWith('new@example.com', '123456');
    expect(mocks.onProfileSaved).not.toHaveBeenCalled();
    expect(mocks.feedback.success).toHaveBeenCalledWith('邮箱已验证并绑定，请重新登录');
    expect(mocks.onReauthenticationRequired).toHaveBeenCalledTimes(1);
  } finally {
    await act(async () => root.unmount());
  }
});
