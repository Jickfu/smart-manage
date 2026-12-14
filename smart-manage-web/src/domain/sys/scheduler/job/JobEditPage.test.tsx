// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { expect, it, vi } from 'vitest';
import { OperationType } from '@/domain/common/page/types';
import { appQueryKeys } from '@/domain/sys/base/app/queryKeys';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import JobEditPage from './JobEditPage';
import { jobApi } from './api';
import { jobQueryKeys } from './queryKeys';
import { jobAccess } from './permissions';

vi.mock('@/domain/common/component/RefSelector', () => ({ default: () => null }));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));

it('Cron 预览跟随字段，后台新版本不能覆盖已编辑的表达式', async () => {
  installJsdomBrowserStubs();
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  client.setQueryData(['current-user-permissions', jobAccess.prefix], ['*']);
  client.setQueryData(appQueryKeys.domainAppsAll(), []);
  client.setQueryData(jobQueryKeys.classes(), []);
  const detail = { id: 'task', version: 1, cronExpression: '0 0 8 * * ?' };
  client.setQueryData(jobQueryKeys.detail(detail.id), detail);
  const preview = vi
    .spyOn(jobApi, 'cronPreview')
    .mockImplementation(async (expression) => [`预览 ${expression}`]);
  const container = document.createElement('div');
  document.body.append(container);
  const root = createRoot(container);
  const waitForPreview = async (expression: string) => {
    await vi.waitFor(async () => {
      await act(async () => new Promise<void>((resolve) => setTimeout(resolve, 0)));
      expect(preview).toHaveBeenCalledWith(expression);
      expect(container.textContent).toContain(`预览 ${expression}`);
    });
  };
  try {
    await act(async () =>
      root.render(
        <QueryClientProvider client={client}>
          <JobEditPage
            appNumber="scheduler"
            tabKey="task"
            componentKey="task"
            title="任务"
            active
            billId={detail.id}
            operationType={OperationType.EDIT}
          />
        </QueryClientProvider>,
      ),
    );
    const input = container.querySelector<HTMLInputElement>('input[id$="_cronExpression"]')!;
    const enter = (expression: string) =>
      act(async () => {
        Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
          input,
          expression,
        );
        input.dispatchEvent(new Event('input', { bubbles: true }));
      });
    expect(input.value).toBe(detail.cronExpression);
    await waitForPreview(detail.cronExpression);
    await enter('');
    expect(container.textContent).not.toContain('预览 ');
    expect(preview).toHaveBeenCalledTimes(1);
    await enter('0 0 9 * * ?');
    await waitForPreview('0 0 9 * * ?');
    await act(async () => {
      client.setQueryData(jobQueryKeys.detail(detail.id), {
        ...detail,
        status: 'ENABLED',
        version: 2,
      });
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
    expect(input.value).toBe('0 0 9 * * ?');
    expect(container.textContent).toContain('预览 0 0 9 * * ?');
    expect(container.textContent).toContain('定时任务已发生变化');
    expect(container.textContent).toContain('已启用');
  } finally {
    await act(async () => root.unmount());
    container.remove();
    client.clear();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  }
});
