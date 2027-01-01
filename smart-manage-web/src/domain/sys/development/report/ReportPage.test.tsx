// @vitest-environment jsdom
import { act, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { App, ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import { openBusinessBill, openPublishedReport } from '@/services/navigationService';
import { useUserStore } from '@/stores/user';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { reportApi } from './api';
import ReportHome from './ReportHome';
import ReportPage from './ReportPage';
import type { ReportResult } from './types';

vi.mock('@/services/navigationService', () => ({
  openBusinessBill: vi.fn(),
  openPublishedReport: vi.fn(),
}));
vi.mock('@/domain/common/chart/SmChart', () => ({
  default: ({ ariaLabel }: { ariaLabel: string }) => <div role="img" aria-label={ariaLabel} />,
}));

const reportKey = 'demo.office.totals';
const period = { startDate: '2026-05-01', endDate: '2026-05-31' };
const total = '9007199254740993.125001';
const model: ReportResult = {
  definition: {
    reportKey,
    name: '报销金额',
    objectKey: 'demo.office.expense',
    sourceVersion: 1,
    fieldId: 'amount',
    fieldType: 'DECIMAL',
    unit: '元',
    scale: 6,
    grouping: 'STATUS',
    statuses: ['B'],
    period: 'MONTH',
  },
  version: 2,
  ...period,
  summary: { workflow: true, count: 2, total, groups: [{ key: 'B', count: 2, total }] },
};
const props = {
  active: true,
  title: '报销金额',
  componentKey: 'demo/office/totals',
  tabKey: 'summary',
  appNumber: 'office',
};
const user = {
  id: '10',
  username: 'test',
  name: '测试',
  currentOrgId: '1',
  themeColor: '',
  assignments: [],
  administrator: false,
  avatar: '',
};
let host: HTMLDivElement;
let root: Root;
let client: QueryClient;

beforeEach(() => {
  installJsdomBrowserStubs();
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  useUserStore.getState().setUserInfo(user);
  client.setQueryData(
    ['current-user-permissions', 'demo:office:totals'],
    ['demo:office:totals:query'],
  );
  vi.spyOn(reportApi, 'query').mockResolvedValue(model);
  vi.spyOn(reportApi, 'home').mockResolvedValue({
    cards: [
      { title: '报销数量', reportKey, kind: 'COUNT', span: 1 },
      { title: '报销合计', reportKey, kind: 'TOTAL', span: 1 },
      { title: '分组图表', reportKey, kind: 'CHART', span: 2 },
    ],
  });
  vi.spyOn(reportApi, 'details').mockResolvedValue({
    records: [{ id: '345', number: 'EXP-345', bizDate: '2026-05-10', status: 'B', value: total }],
    total: 1,
    pageNum: 1,
    pageSize: 10,
  });
  vi.mocked(openBusinessBill).mockResolvedValue({ status: 'menu-opened' });
  vi.mocked(openPublishedReport).mockResolvedValue({ status: 'menu-opened' });
});
afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  host.remove();
  useUserStore.getState().clearUser();
  vi.clearAllMocks();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

async function render(content: ReactNode) {
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider
          theme={{ zeroRuntime: true, token: { motion: false } }}
          button={{ autoInsertSpace: false }}
        >
          <App>{content}</App>
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
}

async function waitFor(check: () => void) {
  const deadline = Date.now() + 4000;
  for (;;) {
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, 10));
    });
    try {
      check();
      return;
    } catch (error) {
      if (Date.now() >= deadline) throw error;
    }
  }
}
const button = (text: string) =>
  [...document.querySelectorAll('button')].find((item) => item.textContent?.includes(text));
const click = (text: string) => act(async () => button(text)!.click());

it('相同报表的三张卡片共用一次查询及刷新，保留精确值，图表与指标均按所见期间定位', async () => {
  await render(<ReportHome application="demo.office" active={false} />);
  expect(reportApi.home).not.toHaveBeenCalled();
  await render(<ReportHome application="demo.office" active />);
  await waitFor(() => expect(host.textContent).toContain(total));
  expect(reportApi.query).toHaveBeenCalledTimes(1);
  expect(host.querySelectorAll('button[aria-label^="刷新"]')).toHaveLength(1);
  await click(total);
  await click('查看报表');
  expect(openPublishedReport).toHaveBeenCalledTimes(2);
  expect(openPublishedReport).toHaveBeenCalledWith(reportKey, period);
  vi.mocked(reportApi.query).mockRejectedValueOnce(
    new ApiError({ source: 'API', apiCode: 100403, message: '授权已撤回' }),
  );
  await act(async () =>
    host.querySelector<HTMLButtonElement>('button[aria-label^="刷新"]')!.click(),
  );
  await waitFor(() => expect(host.textContent).not.toContain('报销合计'));
  expect(host.textContent).not.toContain(total);
  expect(reportApi.query).toHaveBeenCalledTimes(2);
});

it('明细固定汇总版本及起止日期，打开来源时只读，显式定位重置旧条件和明细', async () => {
  const context = { revision: 'first', ...period };
  await render(<ReportPage {...props} context={context} />);
  await waitFor(() => expect(button('已提交')).toBeDefined());
  await click('已提交');
  await waitFor(() => expect(button('EXP-345')).toBeDefined());
  expect(reportApi.details).toHaveBeenCalledWith(
    expect.objectContaining({ reportKey, version: 2, groupKey: 'B', ...period }),
    expect.any(AbortSignal),
  );
  await click('EXP-345');
  expect(openBusinessBill).toHaveBeenCalledWith({
    objectKey: 'demo.office.expense',
    id: '345',
    editable: false,
  });
  await click('已提交');
  await waitFor(() => expect(button('EXP-345')).toBeDefined());
  const next = { startDate: '2026-07-01', endDate: '2026-07-31' };
  await render(<ReportPage {...props} context={{ revision: 'second', ...next }} />);
  await waitFor(() => expect(button('EXP-345')).toBeUndefined());
  expect(reportApi.query).toHaveBeenLastCalledWith({ reportKey, ...next }, expect.any(AbortSignal));
  const changed = vi.mocked(reportApi.query).mock.calls.length;
  await render(<ReportPage {...props} context={{ revision: 'second', ...next }} />);
  expect(reportApi.query).toHaveBeenCalledTimes(changed);
});

it.each([100403, 100404, 100409])(
  '明细返回 %i 时关闭弹框并撤销旧汇总，重新核权失败不恢复旧值',
  async (apiCode) => {
    await render(<ReportPage {...props} />);
    await waitFor(() => expect(button('已提交')).toBeDefined());
    vi.mocked(reportApi.details).mockRejectedValueOnce(
      new ApiError({ source: 'API', message: '明细失效', apiCode }),
    );
    vi.mocked(reportApi.query).mockRejectedValueOnce(
      new ApiError({ source: 'TIMEOUT', message: '核对超时' }),
    );
    await click('已提交');
    await waitFor(() => expect(reportApi.query).toHaveBeenCalledTimes(2));
    expect(document.body.textContent).not.toContain(total);
    expect(document.querySelector('[role="dialog"]')).toBeNull();
    expect(reportApi.details).toHaveBeenCalledTimes(1);
  },
);

it('明细普通网络异常只允许用户手动重试', async () => {
  await render(<ReportPage {...props} />);
  await waitFor(() => expect(button('已提交')).toBeDefined());
  vi.mocked(reportApi.details).mockRejectedValueOnce(
    new ApiError({ source: 'NETWORK', message: '网络异常' }),
  );
  await click('已提交');
  await waitFor(() => expect(button('重试')).toBeDefined());
  expect(reportApi.query).toHaveBeenCalledTimes(1);
  expect(reportApi.details).toHaveBeenCalledTimes(1);
  expect(host.textContent).toContain(total);
});

it('切换组织后不得显示旧合计，授权被撤回时隐藏统计及明细', async () => {
  await render(<ReportPage {...props} />);
  await waitFor(() => expect(host.textContent).toContain(total));
  vi.mocked(reportApi.query).mockResolvedValue({
    ...model,
    summary: { ...model.summary, count: 0, total: null, groups: [] },
  });
  await act(async () => useUserStore.getState().setUserInfo({ ...user, currentOrgId: '2' }));
  await waitFor(() => expect(host.textContent).toContain('当前范围暂无单据'));
  expect(host.textContent).not.toContain(total);
  await act(async () => {
    client.setQueryData(['current-user-permissions', 'demo:office:totals'], []);
  });
  await waitFor(() => expect(host.textContent).toContain('没有当前报表的查询权限'));
  expect(button('已提交')).toBeUndefined();
  expect(reportApi.details).not.toHaveBeenCalled();
});
