// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { onlineManager, QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { App, ConfigProvider } from 'antd';
import { expect, it, vi } from 'vitest';
import { OperationConfirmProvider } from '@/domain/common/component/OperationConfirmProvider';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import DomainListPage from './DomainListPage';
import { domainApi } from './api';
import { domainAccess } from './permissions';
import { domainQueryKeys } from './queryKeys';
import { appQueryKeys } from '../app/queryKeys';
import { featureQueryKeys } from '../feature/queryKeys';
import { menuQueryKeys } from '../menu/queryKeys';
import { permissionQueryKeys } from '../permission/queryKeys';

it('领域保存后关闭弹框，重新打开时须等到新版本，读取失败只能重试', async () => {
  installJsdomBrowserStubs();
  const wasOnline = onlineManager.isOnline();
  vi.useFakeTimers();
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  client.setQueryData(
    ['current-user-permissions', domainAccess.prefix],
    [domainAccess.permissions.list],
  );
  const catalogs = [
    appQueryKeys.domainAppsAll(),
    featureQueryKeys.catalog(),
    menuQueryKeys.catalog(),
    permissionQueryKeys.catalog(),
  ];
  for (const key of catalogs) client.setQueryData(key, []);
  client.setQueryData(appQueryKeys.list({ domainId: '11' }), { records: [], total: 0 });
  let record = { id: '11', number: 'DEMO', name: '演示', version: 1, seq: 1, enabled: true };
  vi.spyOn(domainApi, 'listPage').mockImplementation(async () => ({
    records: [record],
    pageNum: 1,
    pageSize: 20,
    total: 1,
  }));
  const detail = vi.spyOn(domainApi, 'detail').mockImplementation(async () => record);
  const save = vi.spyOn(domainApi, 'save').mockImplementation(async ({ name }) => {
    record = { ...record, name, version: record.version + 1 };
    return record.id;
  });
  const container = document.createElement('div');
  document.body.append(container);
  const root = createRoot(container);
  const settle = () =>
    act(async () => {
      await vi.advanceTimersByTimeAsync(50);
    });
  const click = async (label: string) => {
    const button = [...document.querySelectorAll('button')].find(
      (item) => item.textContent?.replace(/\s/g, '') === label,
    )!;
    await act(async () => button.click());
    await settle();
  };
  try {
    await act(async () =>
      root.render(
        <QueryClientProvider client={client}>
          <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
            <App>
              <OperationConfirmProvider>
                <DomainListPage
                  appNumber="base"
                  componentKey="sys/base/domain"
                  tabKey="domain"
                  title="领域"
                  active
                />
              </OperationConfirmProvider>
            </App>
          </ConfigProvider>
        </QueryClientProvider>,
      ),
    );
    await settle();
    expect(container.textContent).toContain(record.number);
    expect(
      Array.from(container.querySelectorAll('button')).some(
        (button) => button.textContent === record.number,
      ),
    ).toBe(false);
    const grant = async (permissions: string[]) => {
      await act(async () => {
        client.setQueryData(['current-user-permissions', domainAccess.prefix], permissions);
      });
      await settle();
    };
    await grant([domainAccess.permissions.list, domainAccess.permissions.detail]);
    await click(record.number);
    expect(
      document.querySelector<HTMLInputElement>('[role="dialog"] input[id$="_name"]')!.disabled,
    ).toBe(true);
    await click('关闭');
    await grant(['*']);
    detail.mockClear();
    for (const [index, name] of ['演示一', '演示二'].entries()) {
      if (index === 1) {
        expect(detail).toHaveBeenCalledTimes(1);
        detail.mockImplementationOnce(async () => {
          await new Promise((resolve) => setTimeout(resolve, 100));
          throw new Error('详情暂不可用');
        });
        await click(record.number);
        const field = document.querySelector<HTMLInputElement>(
          '[role="dialog"] input[id$="_name"]',
        )!;
        expect(field.disabled).toBe(true);
        expect(field.value).toBe('');
        await settle();
        await click('保存');
        expect(save).toHaveBeenCalledOnce();
        await click('重试');
      } else {
        onlineManager.setOnline(false);
        await click(record.number);
        expect(client.getQueryState(domainQueryKeys.detail(record.id))?.fetchStatus).toBe('paused');
        expect(
          document.querySelector<HTMLInputElement>('[role="dialog"] input[id$="_name"]')!.disabled,
        ).toBe(true);
        await click('保存');
        expect(save).not.toHaveBeenCalled();
        await act(async () => onlineManager.setOnline(true));
        await settle();
      }
      const input = document.querySelector<HTMLInputElement>('[role="dialog"] input[id$="_name"]')!;
      expect(input.value).toBe(record.name);
      expect(
        document.querySelector<HTMLInputElement>('[role="dialog"] input[id$="_number"]')!.disabled,
      ).toBe(true);
      await act(async () => {
        Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
          input,
          name,
        );
        input.dispatchEvent(new Event('input', { bubbles: true }));
      });
      await click('保存');
      expect(save).toHaveBeenNthCalledWith(
        index + 1,
        expect.objectContaining({ id: record.id, name, version: index + 1 }),
      );
      expect(document.querySelector('[role="dialog"]')).toBeNull();
      expect(container.textContent).toContain(name);
      for (const key of catalogs) expect(client.getQueryState(key)?.isInvalidated).toBe(true);
      expect(client.getQueryState(appQueryKeys.list({ domainId: '11' }))?.isInvalidated).toBe(true);
    }
  } finally {
    await act(async () => root.unmount());
    client.clear();
    onlineManager.setOnline(wasOnline);
    container.remove();
    vi.useRealTimers();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  }
});
