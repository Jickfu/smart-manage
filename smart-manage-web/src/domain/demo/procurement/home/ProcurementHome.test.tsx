// @vitest-environment jsdom
import { ConfigProvider } from 'antd';
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { purchaseRequisitionAccess } from '../purchaseRequisition/permissions';
import { purchaseRequisitionQueryKeys } from '../purchaseRequisition/queryKeys';
import { purchaseRequisitionApi } from '../purchaseRequisition/api';
import ProcurementHome from './ProcurementHome';

vi.mock('@/domain/common/home/QuickLaunchCard', () => ({ default: () => <span>快速发起</span> }));

it('采购概览只按列表权限加载，撤权后隐藏统计和最近单据，保留快速发起', async () => {
  installJsdomBrowserStubs();
  const client = new QueryClient({ defaultOptions: { queries: { staleTime: Infinity } } });
  const key = ['current-user-permissions', purchaseRequisitionAccess.prefix];
  client.setQueryData(key, []);
  const summary = {
    statusCounts: { A: 1 },
    recent: [{ id: '42', number: 'REQ-42', subject: '办公设备', billStatus: 'A' }],
  };
  client.setQueryData(purchaseRequisitionQueryKeys.summary(), summary);
  const fetchSummary = vi.spyOn(purchaseRequisitionApi, 'homeSummary');
  const container = document.createElement('div');
  const root = createRoot(container);
  const mount = () =>
    act(async () =>
      root.render(
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          <QueryClientProvider client={client}>
            <ProcurementHome />
          </QueryClientProvider>
        </ConfigProvider>,
      ),
    );
  try {
    await mount();
    expect(container.textContent).toContain('快速发起');
    expect(container.textContent).not.toContain('最近采购申请');
    expect(fetchSummary).not.toHaveBeenCalled();
    client.setQueryData(key, [purchaseRequisitionAccess.permissions.list]);
    await mount();
    expect(container.textContent).toContain('办公设备');
    client.setQueryData(key, []);
    await mount();
    expect(container.textContent).not.toContain('办公设备');
    expect(container.textContent).toContain('快速发起');
  } finally {
    await act(async () => root.unmount());
    fetchSummary.mockRestore();
    client.clear();
    vi.unstubAllGlobals();
  }
});
