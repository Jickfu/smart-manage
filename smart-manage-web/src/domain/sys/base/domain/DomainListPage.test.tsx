// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { App, ConfigProvider } from 'antd';
import { expect, it, vi } from 'vitest';
import { OperationConfirmProvider } from '@/domain/common/component/OperationConfirmProvider';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import DomainListPage from './DomainListPage';
import { domainApi } from './api';
import { domainAccess } from './permissions';

it('从列表保存领域后关闭弹框，再次编辑同一领域使用新版本', async () => {
  installJsdomBrowserStubs();
  vi.useFakeTimers();
  const client = new QueryClient();
  client.setQueryData(['current-user-permissions', domainAccess.prefix], ['*']);
  let record = { id: '11', number: 'DEMO', name: '演示', version: 1, seq: 1, enabled: true };
  vi.spyOn(domainApi, 'listPage').mockImplementation(async () => ({
    records: [record],
    pageNum: 1,
    pageSize: 20,
    total: 1,
  }));
  vi.spyOn(domainApi, 'detail').mockImplementation(async () => record);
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
    for (const [index, name] of ['演示一', '演示二'].entries()) {
      await click(record.number);
      const input = document.querySelector<HTMLInputElement>('[role="dialog"] input#name')!;
      expect(input.value).toBe(record.name);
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
    }
  } finally {
    await act(async () => root.unmount());
    client.clear();
    container.remove();
    vi.useRealTimers();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  }
});
