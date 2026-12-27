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
    hostTotal: 1,
    hostTelemetryAvailable: 1,
    applicationTotal: 3,
    applicationOnline: 2,
    databaseHealth: 'UP',
    redisHealth: 'UNKNOWN',
    pendingCount: 0,
    firingCount: 1,
    criticalCount: 1,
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
it('首查等待期间不显示空结果，返回无数据后区分空拓扑、无异常与零可用率', async () => {
  client.setQueryData(
    ['current-user-permissions', runtimeMonitorAccess.prefix],
    [runtimeMonitorAccess.permissions.view],
  );
  api.overview.mockImplementationOnce(() => new Promise(() => {}));
  await mount(<MonitorHome active />);
  expect(api.overview).toHaveBeenCalledOnce();
  expect(container.textContent).not.toMatch(/暂无数据|暂无异常|暂无主机|0%/);
  await act(async () => {
    client.setQueryData(['sys-monitor-overview'], {
      hostTotal: 0,
      hostTelemetryAvailable: 0,
      applicationTotal: 0,
      applicationOnline: 0,
      databaseHealth: 'UNKNOWN',
      redisHealth: 'UNKNOWN',
      currentAbnormal: [],
      topology: [],
      pendingCount: 0,
      firingCount: 0,
      criticalCount: 0,
    });
  });
  await vi.waitFor(() => expect(container.textContent).toContain('暂无异常'));
  expect(container.textContent).toContain('暂无主机');
  expect(container.textContent).not.toContain('0%');
  expect(container.querySelectorAll('[role="progressbar"]')).toHaveLength(0);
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
  expect(container.textContent).toContain('告警中有 1 条严重告警');
  expect(container.textContent).toContain('当前异常 · 共 1 条');
  expect(container.querySelector('[aria-label="主机遥测可用率"]')?.textContent).toContain('100%');
  expect(container.querySelector('[aria-label="实例在线率"]')?.textContent).toContain('66.67%');
  const refresh = container.querySelector<HTMLButtonElement>('button[aria-label="刷新运维总览"]')!;
  expect(refresh.textContent).toBe('');
  await act(async () => refresh.click());
  expect(api.overview).toHaveBeenCalledTimes(2);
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
