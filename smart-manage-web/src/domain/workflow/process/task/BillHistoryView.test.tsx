// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { useBillHistory } from '@/domain/common/bill/useBillHistory';
import {
  registerDomainExtensions,
  type DomainViewProps,
} from '@/domain/common/registry/domainExtensions';
import workflow from '../../extensions';
import BillHistoryView from './BillHistoryView';

vi.mock('./ApprovalView', () => ({
  default: ({ resourceId, context, onBack }: DomainViewProps) => (
    <button onClick={onBack}>
      {[resourceId, context?.businessId, context?.initialMode, context?.businessAuthorized].join(
        '/',
      )}
    </button>
  ),
}));
registerDomainExtensions([workflow]);
const load = vi.fn();
const refresh = vi.fn();
let root: Root;
let client: QueryClient;
let host: HTMLDivElement;
function Page({ canRead = true, id = '1' }: { canRead?: boolean; id?: string }) {
  const history = useBillHistory({
    viewKey: 'workflow.approval',
    businessType: 'test.bill',
    active: true,
    canRead,
    record: { id, currentInstanceId: '90' },
    loadHistory: load,
    onReturn: refresh,
  });
  return (
    <>
      {history.actions.map((action) => (
        <button key={action.key} onClick={action.onClick}>
          {action.label}
        </button>
      ))}
      {history.view}
      {history.dialog}
    </>
  );
}
beforeEach(() => {
  installJsdomBrowserStubs();
  vi.clearAllMocks();
  load.mockResolvedValue([{ instanceId: '90', state: 'RUNNING', createTime: '2026-03-21' }]);
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
});
afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  host.remove();
  vi.unstubAllGlobals();
});
async function render(canRead = true, id = '1') {
  await act(async () =>
    root.render(
      <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
        <QueryClientProvider client={client}>
          <Page canRead={canRead} id={id} />
        </QueryClientProvider>
      </ConfigProvider>,
    ),
  );
}
async function click(label: string) {
  const button = [...host.querySelectorAll('button')].find(
    (element) => element.textContent?.replace(/\s/g, '') === label,
  );
  await act(async () => button!.click());
}
async function waitForText(text: string) {
  await vi.waitFor(async () => {
    await act(async () => new Promise<void>((resolve) => setTimeout(resolve, 10)));
    expect(host.textContent).toContain(text);
  });
}
it.each([
  ['查看流程图', 'workflow'],
  ['查看审批意见', 'opinions'],
])('原单%s先查单据权限和本轮归属，保留原单授权标志', async (label, mode) => {
  await render();
  expect(load).not.toHaveBeenCalled();
  await click(label);
  const result = '90/1/' + mode + '/true';
  await waitForText(result);
  expect(load).toHaveBeenCalledWith('1');
  await click(result);
  expect(refresh).toHaveBeenCalledOnce();
  expect(host.textContent).not.toContain(result);
});
it('实例与原单不匹配或详情权限失效时不展示审批材料', async () => {
  load.mockResolvedValue([]);
  await render();
  await click('查看审批意见');
  await waitForText('此单据没有对应的审批轮次');
  expect(host.textContent).not.toContain('90/1');
  await render(false);
  expect(host.textContent).toBe('');
  await render(true, '2');
  expect(load).toHaveBeenCalledOnce();
});

const rounds = [
  { instanceId: '91', state: 'RUNNING', createTime: '2026-03-22' },
  { instanceId: '90', state: 'REJECTED', createTime: '2026-03-21' },
];

it.each(['查看流程图', '查看审批意见'])(
  '原单重新提交后，从过期列表%s仍打开最新轮次',
  async (label) => {
    load.mockResolvedValue(rounds);
    await render();
    await click(label);
    await waitForText('91/1/');
    expect(host.textContent).not.toContain('90/1/');
  },
);

it('从审批轮次明确选中的历史记录不跳到最新轮次', async () => {
  load.mockResolvedValue(rounds);
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <BillHistoryView
          active
          resourceId="90"
          context={{
            businessType: 'test.bill',
            businessId: '1',
            initialMode: 'opinions',
            historySelection: 'explicit',
          }}
          loadHistory={load}
        />
      </QueryClientProvider>,
    ),
  );
  await waitForText('90/1/opinions/true');
});

it('重开时原单轮次复核失败，不沿用旧缓存，重试成功后才显示', async () => {
  await render();
  await click('查看审批意见');
  await waitForText('90/1/opinions/true');
  await click('90/1/opinions/true');
  load.mockRejectedValueOnce(new Error('重新验证失败'));
  await click('查看审批意见');
  await waitForText('加载失败');
  expect(host.textContent).not.toContain('90/1/');
  await click('重试');
  await waitForText('90/1/opinions/true');
});
