// @vitest-environment jsdom
import { act, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import '@/domain/common/registry/registry.gen';
import { OperationType } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { menuQueryKeys } from '../../base/menu/queryKeys';
import { recordAccess } from '../../message/email/permissions';
import { runtimeMonitorAccess } from '../runtime/permissions';
import IncidentDetail from '../alert/IncidentDetail';
import MonitorHome from './MonitorHome';

const api = vi.hoisted(() => ({
  overview: vi.fn(),
  incidents: vi.fn(),
  notifications: vi.fn(),
  openApp: vi.fn(),
}));
vi.mock('@/services/navigationService', () => ({ openApp: api.openApp }));
vi.mock('./api', () => ({ monitorOverviewApi: api.overview }));
vi.mock('../alert/api', () => ({ monitorAlertApi: api }));
vi.mock('@/domain/common/home/QuickLaunchCard', () => ({ default: () => <div>快捷入口</div> }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ fromError: vi.fn() }),
}));

let client: QueryClient;
let root: Root;
let container: HTMLDivElement;
const event = {
  id: '38',
  severity: 'CRITICAL',
  ruleCode: 'HOST_CPU_HIGH',
  scopeType: 'HOST',
  scopeId: 'host1',
  summary: '主机压力',
  ruleName: '主机告警',
  status: 'FIRING',
  startedAt: '2026-09-02 10:10:00',
};
beforeEach(() => {
  installJsdomBrowserStubs();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  useWorkbenchStore.getState().initWorkspace('monitor', {
    id: '30',
    number: 'monitor',
    name: '运维中心',
    domainNumber: 'sys',
    icon: '',
    iconColor: '',
    seq: 1,
    description: '',
  });
  api.overview.mockResolvedValue({
    currentAbnormal: [event],
    pendingCount: 0,
    firingCount: 1,
    topology: [],
    sampledAt: event.startedAt,
    observerInstanceId: 'node-1',
  });
});
afterEach(async () => {
  await act(async () => root.unmount());
  container.remove();
  client.clear();
  vi.restoreAllMocks();
  vi.resetAllMocks();
  vi.unstubAllGlobals();
  useWorkbenchStore.setState(useWorkbenchStore.getInitialState(), true);
});
async function mount(children: ReactNode) {
  await act(async () =>
    root.render(
      <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
        <QueryClientProvider client={client}>{children}</QueryClientProvider>
      </ConfigProvider>,
    ),
  );
}
function button(label: string) {
  return [...document.querySelectorAll('button')].find(
    (element) => element.textContent?.replace(/\s/g, '') === label,
  );
}
it('仅日志角色保留快捷入口，不请求总览也不显示缓存中的异常', async () => {
  client.setQueryData(['current-user-permissions', runtimeMonitorAccess.prefix], []);
  client.setQueryData(['sys-monitor-overview'], { currentAbnormal: [event] });
  await mount(<MonitorHome active />);
  expect(container.textContent).toContain('快捷入口');
  expect(container.textContent).not.toContain(event.summary);
  expect(api.overview).not.toHaveBeenCalled();
});
it('总览关联事件和主机，重新定位复用页签且更新条件', async () => {
  client.setQueryData(
    ['current-user-permissions', runtimeMonitorAccess.prefix],
    [runtimeMonitorAccess.permissions.view],
  );
  client.setQueryData(menuQueryKeys.userByApp('monitor'), {
    routes: [
      {
        level: 1,
        number: 'monitor_alert',
        targetType: 'INTERNAL_PAGE',
        component: 'sys/monitor/alert',
      },
      {
        level: 1,
        number: 'runtime_monitor',
        targetType: 'INTERNAL_PAGE',
        component: 'sys/monitor/runtime',
      },
    ],
  });
  await mount(<MonitorHome active />);
  await act(async () => {
    await vi.waitFor(() => expect(client.getQueryData(['sys-monitor-overview'])).toBeDefined());
  });
  expect(container.textContent).toContain('node-1');
  const tab = (key: string) =>
    useWorkbenchStore
      .getState()
      .workspaces.monitor!.contentTabs.find((item) => item.componentKey === key);
  await act(async () => button(event.ruleName)!.click());
  expect(tab('sys/monitor/alert')?.context?.incidentId).toBe(event.id);
  await act(async () => button('查看全部')!.click());
  expect(tab('sys/monitor/alert')?.context?.status).toBe('ACTIVE');
  expect(tab('sys/monitor/alert')?.context?.incidentId).toBeUndefined();
  await act(async () => button('主机·host1')!.click());
  expect(tab('sys/monitor/runtime')?.context?.hostId).toBe('host1');
});
it.each([false, true])(
  '按 ID 重读已恢复告警并按邮件详情权限控制跳转（授权 %s）',
  async (granted) => {
    client.setQueryData(
      ['current-user-permissions', recordAccess.prefix],
      granted ? [recordAccess.permissions.detail] : [],
    );
    api.openApp.mockResolvedValue({ status: 'activated' });
    api.incidents.mockResolvedValue({ records: [{ ...event, status: 'RECOVERED' }] });
    api.notifications.mockResolvedValue({
      total: 1,
      records: [
        {
          id: '8',
          status: 'SUCCESS',
          notificationType: 'FIRING',
          attemptCount: 1,
          emailTaskId: '14',
          deliveryStatus: 'SUCCESS',
        },
      ],
    });
    await mount(<IncidentDetail id={event.id} appNumber="monitor" rules={[]} onClose={vi.fn()} />);
    await act(async () => {
      await vi.waitFor(() => expect(api.notifications).toHaveBeenCalled());
    });
    expect(document.body.textContent).toContain('已入队');
    expect(document.body.textContent).toContain('已恢复');
    if (granted) {
      useWorkbenchStore.getState().initWorkspace('message', {
        id: '36',
        number: 'message',
        name: '消息服务',
        domainNumber: 'sys',
        icon: '',
        iconColor: '',
        seq: 2,
        description: '',
      });
      await act(async () => button('SMTP已接受')!.click());
      expect(api.openApp).toHaveBeenCalledWith('message');
      const tab = useWorkbenchStore
        .getState()
        .workspaces.message?.contentTabs.find(
          (entry) => entry.componentKey === 'sys/message/email-record/detail',
        );
      expect(tab).toMatchObject({
        pageType: 'EDIT',
        billId: '14',
        operationType: OperationType.VIEW,
      });
    } else {
      expect(document.body.textContent).not.toContain('SMTP 已接受');
    }
    expect(api.incidents).toHaveBeenCalledWith({ incidentId: event.id, pageSize: 1, pageNum: 1 });
    expect(api.notifications).toHaveBeenCalledWith(event.id, 1, 5);
  },
);
