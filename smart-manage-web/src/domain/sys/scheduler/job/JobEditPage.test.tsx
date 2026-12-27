// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { expect, it, vi } from 'vitest';
import { OperationType } from '@/domain/common/page/types';
import { appQueryKeys } from '@/domain/sys/base/app/queryKeys';
import * as appApi from '@/domain/sys/base/app/api';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import JobEditPage from './JobEditPage';
import { jobApi } from './api';
import { jobQueryKeys } from './queryKeys';
import { jobAccess } from './permissions';

vi.mock('@/domain/common/component/RefSelector', () => ({ default: () => null }));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));

it.each([false, true])('只读详情不请求编辑数据，Cron 预览权限为 %s', async (canPreview) => {
  installJsdomBrowserStubs();
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  const { detail, save } = jobAccess.permissions;
  // 同一工作台另一页签的新增请求和执行类查询曾失败。
  for (const queryKey of [jobQueryKeys.createNewData(), jobQueryKeys.classes()]) {
    await client.prefetchQuery({
      queryKey,
      queryFn: async () => {
        throw new Error('编辑数据读取失败');
      },
    });
  }
  client.setQueryData(
    ['current-user-permissions', jobAccess.prefix],
    canPreview ? [detail, save] : [detail],
  );
  const job = {
    id: 'task',
    version: 1,
    cronExpression: '0 0 8 * * ?',
    jobClassName: 'sm.test.ReportJob',
  };
  client.setQueryData(jobQueryKeys.detail(job.id), job);
  const apps = vi.spyOn(appApi, 'fetchAppsAll').mockResolvedValue([]);
  const classes = vi.spyOn(jobApi, 'classes').mockResolvedValue([]);
  const preview = vi.spyOn(jobApi, 'cronPreview').mockResolvedValue(['2026-12-26 08:00:00']);
  const container = document.createElement('div');
  const root = createRoot(container);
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
            billId={job.id}
            operationType={OperationType.VIEW}
          />
        </QueryClientProvider>,
      ),
    );
    expect(container.textContent).toContain(job.jobClassName);
    expect(container.textContent).not.toContain('保存');
    expect(container.textContent).not.toContain('常用执行频率');
    expect(classes).not.toHaveBeenCalled();
    expect(apps).not.toHaveBeenCalled();
    expect(preview).toHaveBeenCalledTimes(canPreview ? 1 : 0);
  } finally {
    await act(async () => root.unmount());
    client.clear();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  }
});

it('Cron 预览跟随字段，后台新版本不能覆盖已编辑的表达式', async () => {
  installJsdomBrowserStubs();
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  client.setQueryData(['current-user-permissions', jobAccess.prefix], ['*']);
  client.setQueryData(appQueryKeys.domainAppsAll(), []);
  client.setQueryData(jobQueryKeys.classes(), []);
  await client.prefetchQuery({
    queryKey: jobQueryKeys.createNewData(),
    queryFn: async () => {
      throw new Error('新增默认值读取失败');
    },
  });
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
