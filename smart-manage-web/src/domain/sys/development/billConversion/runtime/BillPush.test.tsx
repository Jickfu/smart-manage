// @vitest-environment jsdom
import { act, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import { OperationConfirmProvider } from '@/domain/common/component/OperationConfirmProvider';
import { beijingNow, DATE_FORMAT, parseBeijingTime } from '@/domain/common/component/beijingTime';
import { registerDomainExtensions } from '@/domain/common/registry/domainExtensions';
import { openBusinessBill } from '@/services/navigationService';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { billQueryKeys } from '../../billRuntime/queryKeys';
import { billPushApi } from './api';
import { pushReceiptKey } from './pushReceipt';
import PushDialog from './PushDialog';
import RelationsDialog from './RelationsDialog';
import type { BillRelation, PushOption, PushResult } from './types';

const feedback = vi.hoisted(() => ({ success: vi.fn(), fromError: vi.fn(), warning: vi.fn() }));
vi.mock('@/services/navigationService', () => ({ openBusinessBill: vi.fn() }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => feedback,
}));
vi.mock('./api', () => ({
  billPushApi: { options: vi.fn(), execute: vi.fn(), relations: vi.fn() },
}));
vi.mock('@/domain/common/component/BeijingDatePicker', () => ({
  BeijingDatePicker: ({
    onChange,
  }: {
    onChange: (value: ReturnType<typeof beijingNow>) => void;
  }) => (
    <button onClick={() => onChange(parseBeijingTime('2022-10-11', DATE_FORMAT))}>更改日期</button>
  ),
}));

const source = { objectKey: 'demo.office.request', expectedOrgId: '11', id: '999999999999999999' };
const option: PushOption = {
  name: '按行转换',
  targetName: '报销单',
  targetKey: 'test.office.expense',
  ruleId: '23',
  publishedVersion: 4,
  allowRepeat: false,
  hasWriteback: true,
};
const target: PushResult = {
  objectKey: option.targetKey,
  id: '999999999999999998',
  number: 'EXP-1',
  name: '报销单',
  editable: true,
  replayed: false,
};
const key = pushReceiptKey('10', source);
const close = vi.fn();
let root: Root;
let host: HTMLElement;
let client: QueryClient;

registerDomainExtensions([
  {
    views: {},
    billQueries: {
      [target.objectKey]: (id) => [
        ['test', 'list'],
        ['test', 'detail', id],
      ],
    },
  },
]);

beforeEach(() => {
  installJsdomBrowserStubs();
  vi.clearAllMocks();
  vi.mocked(billPushApi.options).mockResolvedValue([option]);
  vi.mocked(billPushApi.execute).mockResolvedValue(target);
  vi.mocked(openBusinessBill).mockResolvedValue({ status: 'menu-opened' });
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
});
afterEach(async () => {
  await act(async () => root.unmount());
  host.remove();
  client.clear();
  sessionStorage.clear();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

async function settle() {
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
}
async function render(
  content: ReactNode = (
    <PushDialog userId="10" bill={source} version={7} number="REQ-1" onClose={close} />
  ),
) {
  await act(async () =>
    root.render(
      <ConfigProvider
        button={{ autoInsertSpace: false }}
        theme={{ zeroRuntime: true, token: { motion: false } }}
      >
        <QueryClientProvider client={client}>
          <OperationConfirmProvider>{content}</OperationConfirmProvider>
        </QueryClientProvider>
      </ConfigProvider>,
    ),
  );
  await settle();
}

function button(text: string) {
  return [...document.querySelectorAll('button')]
    .filter((item) => item.textContent === text)
    .at(-1);
}
async function click(text: string) {
  await act(async () => button(text)!.click());
  await settle();
}

it('多条规则必须显式选择，切换日期重新筛选并清空选择，确认参数与提交内容一致', async () => {
  const other = { ...option, ruleId: '24', name: '重复规则', allowRepeat: true };
  vi.mocked(billPushApi.options).mockResolvedValue([option, other]);
  await render();
  expect(billPushApi.options).toHaveBeenCalledWith(
    {
      ...source,
      version: 7,
      businessDate: beijingNow().format(DATE_FORMAT),
    },
    expect.any(AbortSignal),
  );
  expect(button('下推')?.disabled).toBe(true);
  const select = () =>
    act(async () =>
      document.querySelector<HTMLInputElement>('input[aria-label="重复规则"]')!.click(),
    );
  await select();
  expect(button('下推')?.disabled).toBe(false);
  await click('更改日期');
  expect(button('下推')?.disabled).toBe(true);
  expect(billPushApi.options).toHaveBeenLastCalledWith(
    {
      ...source,
      version: 7,
      businessDate: '2022-10-11',
    },
    expect.any(AbortSignal),
  );
  await select();
  await click('下推');
  expect(document.body.textContent).toContain('允许重复下推');
  expect(document.body.textContent).toContain('后续修改、删除目标单会相应调整');
  expect(billPushApi.execute).not.toHaveBeenCalled();
  await click('确认下推');
  expect(billPushApi.execute).toHaveBeenCalledExactlyOnceWith({
    ...source,
    version: 7,
    ruleId: '24',
    publishedVersion: 4,
    businessDate: '2022-10-11',
    requestId: expect.any(String),
  });
});

it('超时后从另一入口重试，沿用同一请求、旧版本与业务日期，成功后只刷新两端单据并跳转', async () => {
  const failure = new ApiError({ source: 'TIMEOUT', message: '超时' });
  vi.mocked(billPushApi.execute)
    .mockRejectedValueOnce(failure)
    .mockResolvedValueOnce({ ...target, replayed: true });
  const revision = { objectKey: source.objectKey, publishedVersion: 3 };
  const keys = [
    billQueryKeys.list(revision),
    billQueryKeys.detail(revision, source.id),
    ['test', 'list'],
    ['test', 'detail', target.id],
  ];
  const unrelated = billQueryKeys.detail(revision, 'other');
  for (const queryKey of [...keys, unrelated]) client.setQueryData(queryKey, {});
  await render();
  await click('下推');
  await click('确认下推');
  expect(feedback.fromError).toHaveBeenCalledExactlyOnceWith(failure);
  const original = vi.mocked(billPushApi.execute).mock.calls[0]![0];
  expect(JSON.parse(sessionStorage.getItem(key)!)).toEqual(original);
  expect(openBusinessBill).not.toHaveBeenCalled();
  await click('取消');
  await render(null);
  await render(<PushDialog userId="10" bill={source} version={8} number="REQ-1" onClose={close} />);
  expect(billPushApi.options).toHaveBeenCalledTimes(1);
  await click('按原请求重试');
  await click('重试');
  expect(billPushApi.execute).toHaveBeenLastCalledWith(original);
  expect(sessionStorage.getItem(key)).toBeNull();
  expect(openBusinessBill).toHaveBeenCalledExactlyOnceWith({ ...target, replayed: true });
  expect(close).toHaveBeenCalledOnce();
  expect(keys.every((queryKey) => client.getQueryState(queryKey)?.isInvalidated)).toBe(true);
  expect(client.getQueryState(unrelated)?.isInvalidated).toBe(false);
});

it('明确拒绝后不留下未知请求，原确认框内的重试保持原请求标识', async () => {
  vi.mocked(billPushApi.execute).mockRejectedValueOnce(
    new ApiError({ source: 'API', apiCode: 100409, message: '已变更' }),
  );
  await render();
  await click('下推');
  await click('确认下推');
  expect(sessionStorage.getItem(key)).toBeNull();
  await click('确认下推');
  expect(billPushApi.execute).toHaveBeenCalledTimes(2);
  expect(vi.mocked(billPushApi.execute).mock.calls[0]).toEqual(
    vi.mocked(billPushApi.execute).mock.calls[1],
  );
});

it('收到系统异常时仍保留原请求以核对结果', async () => {
  vi.mocked(billPushApi.execute).mockRejectedValueOnce(
    new ApiError({ source: 'API', httpStatus: 200, apiCode: 100500, message: '系统异常' }),
  );
  await render();
  await click('下推');
  await click('确认下推');
  expect(JSON.parse(sessionStorage.getItem(key)!)).toEqual(
    vi.mocked(billPushApi.execute).mock.calls[0]![0],
  );
});

it('未命中可见规则时展示操作建议，不发起下推', async () => {
  vi.mocked(billPushApi.options).mockResolvedValue([]);
  await render();
  expect(document.body.textContent).toContain('没有可用的下推规则');
  expect(button('下推')?.disabled).toBe(true);
  expect(billPushApi.execute).not.toHaveBeenCalled();
});

it('联查区分上下游，已删除目标保留历史且不能打开，其他目标按当前访问结果导航', async () => {
  const relation: BillRelation = {
    ...target,
    direction: 'DOWNSTREAM',
    deleted: true,
    ruleName: '历史规则',
    publishedVersion: 5,
    createdAt: '2026-12-03 12:45:00',
    rows: [
      {
        sourceEntryName: '申请明细',
        sourceRowId: '621',
        targetEntryName: '费用明细',
        targetRowId: '622',
        deleted: true,
      },
    ],
  };
  const upstream: BillRelation = {
    ...relation,
    direction: 'UPSTREAM',
    id: '101',
    number: 'SRC-1',
    deleted: false,
    editable: false,
    rows: [],
  };
  vi.mocked(billPushApi.relations).mockResolvedValue([relation, upstream]);
  await render(<RelationsDialog bill={source} number="REQ-1" onClose={close} />);
  expect(billPushApi.relations).toHaveBeenCalledWith(source, expect.any(AbortSignal));
  expect(document.body.textContent).toContain('上游');
  expect(document.body.textContent).toContain('下游');
  expect(document.body.textContent).toContain('EXP-1（已删除）');
  expect(button('EXP-1')).toBeUndefined();
  await act(async () =>
    document.querySelector<HTMLButtonElement>('button[aria-expanded="false"]')!.click(),
  );
  expect(document.body.textContent).toContain('费用明细');
  expect(document.body.textContent).toContain('622');
  await click('SRC-1');
  expect(openBusinessBill).toHaveBeenCalledExactlyOnceWith(upstream);
  expect(close).toHaveBeenCalledOnce();
});
