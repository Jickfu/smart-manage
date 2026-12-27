// @vitest-environment jsdom
import { ConfigProvider } from 'antd';
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { OperationType } from '@/domain/common/page/types';
import { componentKeys } from '../../componentKeys';
import { purchaseRequisitionAccess } from '../purchaseRequisition/permissions';
import { purchaseRequisitionQueryKeys } from '../purchaseRequisition/queryKeys';
import { purchaseRequisitionApi } from '../purchaseRequisition/api';
import ProcurementHome from './ProcurementHome';

vi.mock('@/domain/common/home/QuickLaunchCard', () => ({ default: () => <span>快速发起</span> }));
const tabs = vi.hoisted(() => ({ openAddNewTab: vi.fn(), openBillTab: vi.fn() }));
vi.mock('@/stores/workbench', () => ({ useWorkbenchStore: { getState: () => tabs } }));
vi.mock('@/pages/workbench/useMenuNavigation', () => ({
  useMenuNavigation: () => () => undefined,
}));

it('采购统计、详情和新建分别授权，撤权后隐藏统计和最近单据，保留快速发起', async () => {
  installJsdomBrowserStubs();
  const client = new QueryClient({ defaultOptions: { queries: { staleTime: Infinity } } });
  const key = ['current-user-permissions', purchaseRequisitionAccess.prefix];
  client.setQueryData(key, []);
  const summary = {
    statusCounts: { A: '1', B: '0', C: '0', D: '0' },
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
            <ProcurementHome active />
          </QueryClientProvider>
        </ConfigProvider>,
      ),
    );
  try {
    await mount();
    expect(container.textContent).toContain('快速发起');
    expect(container.textContent).not.toContain('最近创建的采购申请');
    expect(fetchSummary).not.toHaveBeenCalled();
    client.setQueryData(key, [purchaseRequisitionAccess.permissions.list]);
    await mount();
    expect(container.textContent).toContain('办公设备');
    const button = (name: string) =>
      [...container.querySelectorAll('button')].find((item) => item.textContent === name);
    expect(button('REQ-42')).toBeUndefined();
    expect(button('新建采购申请')).toBeUndefined();
    expect(button('查看列表')).toBeUndefined();
    client.setQueryData(key, [
      purchaseRequisitionAccess.permissions.list,
      purchaseRequisitionAccess.permissions.detail,
    ]);
    await mount();
    button('REQ-42')!.click();
    expect(tabs.openBillTab).toHaveBeenLastCalledWith(
      'procurement',
      componentKeys.purchaseRequisitionEdit,
      '42',
      OperationType.VIEW,
    );
    client.setQueryData(key, ['*']);
    await mount();
    button('新建采购申请')!.click();
    button('REQ-42')!.click();
    expect(tabs.openAddNewTab).toHaveBeenCalledWith(
      'procurement',
      componentKeys.purchaseRequisitionEdit,
    );
    expect(tabs.openBillTab).toHaveBeenLastCalledWith(
      'procurement',
      componentKeys.purchaseRequisitionEdit,
      '42',
      OperationType.EDIT,
    );
    client.setQueryData(key, []);
    await mount();
    expect(container.textContent).not.toContain('办公设备');
    expect(container.textContent).toContain('快速发起');
  } finally {
    await act(async () => root.unmount());
    fetchSummary.mockRestore();
    client.clear();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  }
});
