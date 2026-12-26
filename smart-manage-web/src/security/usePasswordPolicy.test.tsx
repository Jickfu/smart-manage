// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { ConfigProvider, Form, Input } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { passwordPolicyQueryKey, usePasswordPolicy } from './usePasswordPolicy';

const fetchPolicy = vi.hoisted(() => vi.fn());
vi.mock('@/api/request', () => ({ default: { get: fetchPolicy } }));

function PolicyForm() {
  const policy = usePasswordPolicy(true);
  return (
    <Form>
      <span>{policy.hint}</span>
      <Form.Item name="value" rules={[policy.rule]}>
        <Input />
      </Form.Item>
      <button type="submit">提交</button>
    </Form>
  );
}

it('公共规则刷新失败后清除旧提示，仅在提交时重试，仍失败则阻止提交', async () => {
  installJsdomBrowserStubs();
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const oldPolicy = { minLength: 15, maxLength: 64, complexityEnabled: false };
  client.setQueryData(passwordPolicyQueryKey, oldPolicy);
  const container = document.createElement('div');
  document.body.append(container);
  const root = createRoot(container);
  try {
    fetchPolicy
      .mockRejectedValueOnce(new Error('刷新失败'))
      .mockRejectedValueOnce(new Error('重试失败'))
      .mockResolvedValueOnce({ data: { data: { ...oldPolicy, minLength: 20 } } });
    await act(async () =>
      root.render(
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          <QueryClientProvider client={client}>
            <PolicyForm />
          </QueryClientProvider>
        </ConfigProvider>,
      ),
    );
    await vi.waitFor(() => expect(container.textContent).toContain('提交时将重试'));
    expect(container.textContent).not.toContain('15～64');
    const submit = () => act(async () => container.querySelector('button')!.click());
    await submit();
    await vi.waitFor(() => expect(container.textContent).toContain('密码策略加载失败，请重试'));
    await submit();
    await vi.waitFor(() => expect(container.textContent).toContain('20～64'));
    expect(fetchPolicy).toHaveBeenCalledTimes(3);
  } finally {
    await act(async () => root.unmount());
    container.remove();
    client.clear();
    vi.restoreAllMocks();
  }
});
