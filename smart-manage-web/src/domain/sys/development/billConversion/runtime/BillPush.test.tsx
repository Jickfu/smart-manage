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
import { useUserStore } from '@/stores/user';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { billQueryKeys } from '../../billRuntime/queryKeys';
import { billPushApi } from './api';
import { pushReceiptKey, readPushReceipt, storePushReceipt } from './pushReceipt';
import { quantityIssue, selectedQuantities } from './pushQuantity';
import PushDialog from './PushDialog';
import RelationsDialog from './RelationsDialog';
import { useBillDraw } from './useBillDraw';
import type { BillRelation, PushOption, PushResult, QuantityEntry } from './types';

const feedback = vi.hoisted(() => ({
  success: vi.fn(),
  fromError: vi.fn(),
  warning: vi.fn(),
}));
vi.mock('@/services/navigationService', () => ({ openBusinessBill: vi.fn() }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => feedback,
}));
vi.mock('./api', () => ({
  billPushApi: {
    drawOptions: vi.fn(),
    drawSources: vi.fn(),
    options: vi.fn(),
    execute: vi.fn(),
    batch: vi.fn(),
    relations: vi.fn(),
  },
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

const source = {
  objectKey: 'demo.office.request',
  expectedOrgId: '11',
  id: '999999999999999999',
};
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
const user = {
  id: '10',
  name: '申请人',
  username: 'user',
  currentOrgId: source.expectedOrgId,
  themeColor: '',
  assignments: [],
  administrator: false,
  avatar: '',
};
const rule = {
  ruleId: option.ruleId,
  publishedVersion: option.publishedVersion,
  sourceKey: source.objectKey,
  sourceName: '出差申请',
  name: option.name,
  number: 'TRAVEL_EXPENSE',
};
const summary = {
  id: source.id,
  version: 7,
  number: 'REQ-1',
  bizDate: '2026-02-11',
  billStatus: 'B',
};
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
  useUserStore.getState().setUserInfo(user);
  vi.mocked(billPushApi.drawOptions).mockResolvedValue([rule]);
  vi.mocked(billPushApi.drawSources).mockResolvedValue({
    records: [summary],
    total: 1,
  });
  vi.mocked(billPushApi.options).mockResolvedValue([option]);
  vi.mocked(billPushApi.execute).mockResolvedValue(target);
  vi.mocked(openBusinessBill).mockResolvedValue({ status: 'menu-opened' });
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
  client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
});
afterEach(async () => {
  await act(async () => root.unmount());
  host.remove();
  client.clear();
  sessionStorage.clear();
  useUserStore.getState().clearUser();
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

function DrawPage({ canCreate = true }: { canCreate?: boolean }) {
  const draw = useBillDraw({
    objectKey: target.objectKey,
    canCreate,
    active: true,
  });
  return (
    <>
      {draw.actions.map((action) => (
        <button key={action.key} onClick={action.onClick} disabled={action.disabled}>
          {action.label}
        </button>
      ))}
      {draw.dialog}
    </>
  );
}

async function chooseSource() {
  await act(async () =>
    document.querySelector<HTMLElement>('tr[data-row-key="' + summary.id + '"]')!.click(),
  );
  await click('下一步');
}

it('选单按需查规则、完整单号和当前组织，只生成所选目标及规则版本的草稿', async () => {
  vi.mocked(billPushApi.options).mockResolvedValue([
    { ...option, ruleId: '99', name: '另一规则' },
    { ...option, publishedVersion: 5, name: '新版规则' },
    { ...option, targetKey: 'test.other.order', name: '另一目标' },
    option,
  ]);
  await render(<DrawPage canCreate={false} />);
  expect(button('选单生成')).toBeUndefined();
  await render(<DrawPage />);
  expect(billPushApi.drawOptions).not.toHaveBeenCalled();
  await click('选单生成');
  const targetQuery = {
    targetKey: target.objectKey,
    expectedOrgId: user.currentOrgId,
  };
  expect(billPushApi.drawOptions).toHaveBeenCalledExactlyOnceWith(
    targetQuery,
    expect.any(AbortSignal),
  );
  expect(document.body.textContent).toContain(rule.number);
  expect(billPushApi.drawSources).not.toHaveBeenCalled();
  await click('选择源单');
  expect(document.body.textContent).toContain('已提交');
  expect(button('下一步')?.disabled).toBe(true);
  const input = document.querySelector<HTMLInputElement>('input[placeholder="快速搜索"]')!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
      input,
      ' REQ-1 ',
    );
    input.dispatchEvent(new Event('input', { bubbles: true }));
    input.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
  });
  await settle();
  expect(billPushApi.drawSources).toHaveBeenLastCalledWith({
    ...targetQuery,
    ruleId: rule.ruleId,
    publishedVersion: rule.publishedVersion,
    pageNum: 1,
    pageSize: 20,
    number: summary.number,
  });
  await chooseSource();
  expect(document.body.textContent).not.toMatch(/另一规则|新版规则|另一目标/);
  await click('生成草稿');
  expect(billPushApi.execute).not.toHaveBeenCalled();
  await click('确认下推');
  expect(billPushApi.execute).toHaveBeenCalledExactlyOnceWith({
    ...source,
    version: summary.version,
    ruleId: rule.ruleId,
    publishedVersion: rule.publishedVersion,
    businessDate: beijingNow().format(DATE_FORMAT),
    requestId: expect.any(String),
  });
  expect(openBusinessBill).toHaveBeenCalledExactlyOnceWith(target);
});

const line = {
  id: '990719925474099312',
  label: '工作站',
  position: 2,
  quantity: '8000000000000.000012',
  remaining: '8000000000000.000011',
  used: '0.000001',
};
const countedEntry: QuantityEntry = {
  sourceEntryId: 'items',
  sourceEntryName: '申请明细',
  targetEntryId: 'purchases',
  targetEntryName: '采购明细',
  fieldName: '申请数量',
  precision: 19,
  scale: 6,
  rows: [
    line,
    { ...line, id: '990719925474099313', position: 3, remaining: '0', used: line.quantity },
  ],
};
const partial: PushOption = { ...option, allowRepeat: true, quantityEntries: [countedEntry] };

function selectLine(position: number) {
  return document.querySelector<HTMLInputElement>(
    '[aria-label="勾选申请明细第' + position + '行"]',
  )!;
}
function amountInput() {
  return document.querySelector<HTMLInputElement>('[aria-label="申请明细第2行本次数量"]')!;
}
async function enterAmount(text: string) {
  await act(async () => {
    const input = amountInput();
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, text);
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
}

it('目标端选单按原始行号显示已推和剩余，禁止超量，提交只带行标识与精确数量', async () => {
  vi.mocked(billPushApi.options).mockResolvedValue([partial]);
  await render(<DrawPage />);
  await click('选单生成');
  await click('选择源单');
  await chooseSource();
  expect(document.body.textContent).toContain(line.used);
  expect(document.body.textContent).toContain(line.remaining);
  expect(selectLine(3).disabled).toBe(true);
  expect(button('生成草稿')?.disabled).toBe(true);
  await act(async () => selectLine(2).click());
  expect(amountInput().value).toBe(line.remaining);
  await enterAmount(line.quantity);
  expect(document.body.textContent).toContain('本次数量不能超过剩余量');
  expect(button('生成草稿')?.disabled).toBe(true);
  await enterAmount('8000000000000.000009');
  await click('生成草稿');
  await click('确认下推');
  expect(billPushApi.execute).toHaveBeenCalledExactlyOnceWith(
    expect.objectContaining({
      quantities: [
        { sourceEntryId: 'items', sourceRowId: line.id, quantity: '8000000000000.000009' },
      ],
    }),
  );
});

it('源端下推换业务日期后清空数量，超时后在原弹窗按原行及原数量重试', async () => {
  vi.mocked(billPushApi.options).mockResolvedValue([partial]);
  vi.mocked(billPushApi.execute).mockRejectedValueOnce(
    new ApiError({ source: 'TIMEOUT', message: '超时' }),
  );
  await render();
  await act(async () => selectLine(2).click());
  await click('更改日期');
  expect(button('下推')?.disabled).toBe(true);
  expect(selectLine(2).checked).toBe(false);
  await act(async () => selectLine(2).click());
  await enterAmount('4.500000');
  await click('下推');
  await click('确认下推');
  const command = vi.mocked(billPushApi.execute).mock.calls[0]![0];
  expect(command.quantities).toEqual([
    { sourceEntryId: 'items', sourceRowId: line.id, quantity: '4.5' },
  ]);
  expect(JSON.parse(sessionStorage.getItem(key)!)).toEqual({
    requestId: command.requestId,
    version: 7,
    ruleId: '23',
    publishedVersion: 4,
    businessDate: '2022-10-11',
    partial: true,
  });
  expect(readPushReceipt(key, source)?.command).toBeUndefined();
  await click('取消');
  await click('按原请求重试');
  await click('重试');
  expect(billPushApi.execute).toHaveBeenLastCalledWith(command);
  expect(sessionStorage.getItem(key)).toBeNull();
});

it('分次请求关闭弹窗后仅保留核对信息，选单入口不能整单重试，明确结束核对后须重选', async () => {
  vi.mocked(billPushApi.options).mockResolvedValue([partial]);
  vi.mocked(billPushApi.execute).mockRejectedValueOnce(
    new ApiError({ source: 'TIMEOUT', message: '超时' }),
  );
  await render();
  await act(async () => selectLine(2).click());
  await enterAmount('4.5');
  await click('下推');
  await click('确认下推');
  await click('取消');
  await render(null);
  await render(<DrawPage />);
  await click('选单生成');
  await click('选择源单');
  await chooseSource();
  expect(document.body.textContent).toContain('请先在源单的上下游中核对');
  expect(button('按原请求重试')).toBeUndefined();
  expect(button('生成草稿')).toBeUndefined();
  expect(billPushApi.options).toHaveBeenCalledTimes(1);
  await click('结束核对');
  await click('取消');
  expect(sessionStorage.getItem(key)).not.toBeNull();
  expect(button('生成草稿')).toBeUndefined();
  await click('结束核对');
  await click('已核对，结束核对');
  expect(sessionStorage.getItem(key)).toBeNull();
  expect(button('生成草稿')?.disabled).toBe(true);
  expect(selectLine(2).checked).toBe(false);
  expect(billPushApi.execute).toHaveBeenCalledTimes(1);
});

it('再次核对时按最新可用量显示，不能沿用已经变化的行数量', async () => {
  const refreshed = {
    ...countedEntry,
    rows: [{ ...line, used: '8000000000000.000011', remaining: '0.000001' }],
  };
  vi.mocked(billPushApi.options)
    .mockResolvedValueOnce([partial])
    .mockResolvedValueOnce([{ ...partial, quantityEntries: [refreshed] }]);
  await render();
  await act(async () => selectLine(2).click());
  expect(button('下推')?.disabled).toBe(false);
  await act(async () =>
    document.querySelector<HTMLButtonElement>('[aria-label="刷新剩余量"]')!.click(),
  );
  await settle();
  expect(button('下推')?.disabled).toBe(true);
  expect(selectLine(2).checked).toBe(false);
  await act(async () => selectLine(2).click());
  expect(amountInput().value).toBe('0.000001');
});

it('没有可用余量仍展示来源，不能生成空草稿', async () => {
  vi.mocked(billPushApi.options).mockResolvedValue([
    {
      ...partial,
      quantityEntries: [{ ...countedEntry, rows: [{ ...line, remaining: '0.000000' }] }],
    },
  ]);
  await render();
  expect(document.body.textContent).toContain('工作站');
  expect(selectLine(2).disabled).toBe(true);
  expect(button('下推')?.disabled).toBe(true);
});

it('按字段位数校验正数，跨分录的相同源行标识分别提交', () => {
  for (const invalid of ['', '-1', '0', '0.000000', '1e3', '0.0000001', '10000000000000'])
    expect(quantityIssue(countedEntry, line, invalid)).toBeTruthy();
  const second = {
    ...countedEntry,
    sourceEntryId: 'supplies',
    scale: 0,
    rows: [{ ...line, quantity: '2', remaining: '2', used: '0' }],
  };
  expect(quantityIssue(second, { ...line, remaining: '1' }, '0.1')).toBeTruthy();
  const result = selectedQuantities(
    [countedEntry, second],
    new Map([
      ['supplies', new Map([[line.id, '2']])],
      ['items', new Map([[line.id, '0.000001']])],
    ]),
  );
  expect(result.rows).toEqual([
    { sourceEntryId: 'items', sourceRowId: line.id, quantity: '0.000001' },
    { sourceEntryId: 'supplies', sourceRowId: line.id, quantity: '2' },
  ]);
});

it('日期变更后规则版本不再可用时必须返回重选', async () => {
  vi.mocked(billPushApi.options)
    .mockResolvedValueOnce([option])
    .mockResolvedValueOnce([{ ...option, publishedVersion: 5 }]);
  await render(<DrawPage />);
  await click('选单生成');
  await click('选择源单');
  await chooseSource();
  expect(button('生成草稿')?.disabled).toBe(false);
  await click('更改日期');
  expect(button('生成草稿')?.disabled).toBe(true);
  await click('返回重选');
  expect(button('选择源单')).toBeDefined();
  expect(billPushApi.execute).not.toHaveBeenCalled();
});

it('源单有其他规则的待核对请求时不能在目标端重试或清理', async () => {
  const previous = {
    ...source,
    requestId: 'aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee',
    ruleId: '26',
    version: summary.version,
    publishedVersion: 4,
    businessDate: '2026-01-02',
  };
  storePushReceipt(key, previous);
  await render(<DrawPage />);
  await click('选单生成');
  await click('选择源单');
  await chooseSource();
  expect(document.body.textContent).toContain('请回到源单');
  expect(button('按原请求重试')).toBeUndefined();
  expect(button('结束核对')).toBeUndefined();
  await click('返回重选');
  expect(readPushReceipt(key, source)?.command).toEqual(previous);
  expect(billPushApi.options).not.toHaveBeenCalled();
  expect(billPushApi.execute).not.toHaveBeenCalled();
});

it('等待确认期间切换组织后，旧确认不能向新组织生成单据', async () => {
  await render(<DrawPage />);
  await click('选单生成');
  await click('选择源单');
  await chooseSource();
  await click('生成草稿');
  await act(async () => useUserStore.getState().setUserInfo({ ...user, currentOrgId: '8' }));
  await click('确认下推');
  expect(billPushApi.execute).not.toHaveBeenCalled();
  expect(button('生成草稿')).toBeUndefined();
  expect(sessionStorage.getItem(key)).toBeNull();
});

it('多条规则必须显式选择，切换日期重新筛选并清空选择，确认参数与提交内容一致', async () => {
  const other = {
    ...option,
    ruleId: '24',
    name: '重复规则',
    allowRepeat: true,
  };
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
  expect(readPushReceipt(key, source)?.command).toEqual(original);
  expect(openBusinessBill).not.toHaveBeenCalled();
  await click('取消');
  await render(null);
  await render(<PushDialog userId="10" bill={source} version={8} number="REQ-1" onClose={close} />);
  expect(billPushApi.options).toHaveBeenCalledTimes(1);
  await click('按原请求重试');
  await click('重试');
  expect(billPushApi.execute).toHaveBeenLastCalledWith(original);
  expect(sessionStorage.getItem(key)).toBeNull();
  expect(openBusinessBill).toHaveBeenCalledExactlyOnceWith({
    ...target,
    replayed: true,
  });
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
    new ApiError({
      source: 'API',
      httpStatus: 200,
      apiCode: 100500,
      message: '系统异常',
    }),
  );
  await render();
  await click('下推');
  await click('确认下推');
  expect(readPushReceipt(key, source)?.command).toEqual(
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
    relationId: '500',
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
        quantity: '3.125',
        originalQuantity: '4.25',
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
  expect(document.body.textContent).toContain('4.25');
  expect(document.body.textContent).toContain('3.125');
  expect(document.body.textContent).toContain('已释放');
  await click('SRC-1');
  expect(openBusinessBill).toHaveBeenCalledExactlyOnceWith(upstream);
  expect(close).toHaveBeenCalledOnce();
});

it('多张单据按分配确认，网络异常只重试原命令，成功后清理每张来源的待核对标识', async () => {
  const records = [summary, { ...summary, id: '100001', number: 'REQ-2' }];
  const entry = {
    ...countedEntry,
    rows: [{ ...line, quantity: '10', remaining: '10', used: '0' }],
  };
  vi.mocked(billPushApi.options).mockResolvedValue([
    {
      ...option,
      quantityEntries: [entry],
      hasWriteback: false,
      distribution: { merge: true, append: true, targetVersion: 1, parameters: [] },
    },
  ]);
  client.setQueryData(billQueryKeys.definition(option.targetKey), {
    orgId: user.currentOrgId,
    publishedVersion: 1,
    definition: {
      objectKey: option.targetKey,
      entities: [
        { id: 'head', key: 'head', fields: [] },
        {
          id: 'purchases',
          key: 'items',
          fields: [{ id: 'qty', key: 'quantity', name: '采购数量' }],
        },
      ],
    },
  });
  vi.mocked(billPushApi.batch)
    .mockResolvedValueOnce({
      confirmation: 'preview',
      unavailableCount: 0,
      receipts: [],
      groups: [
        {
          businessDate: summary.bizDate,
          allocations: [[1, 2]],
          preview: {
            head: { values: {}, references: {} },
            entries: { items: [{ values: { quantity: '20' }, references: {} }] },
          },
        },
      ],
    })
    .mockRejectedValueOnce(new Error('response lost'))
    .mockResolvedValueOnce({ receipts: [target], groups: [], unavailableCount: 1 });
  await render(
    <PushDialog
      bill={source}
      records={records}
      userId="10"
      version={7}
      number="2 张源单"
      onClose={close}
    />,
  );
  await click('下一步');
  await settle();
  await act(async () =>
    document.querySelector<HTMLInputElement>('thead input[type="checkbox"]')!.click(),
  );
  const search = document.querySelector<HTMLInputElement>('input[aria-label="搜索待分配明细"]')!;
  const filter = async (keyword: string) =>
    act(async () => {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
        search,
        keyword,
      );
      search.dispatchEvent(new Event('input', { bubbles: true }));
    });
  await filter('REQ-2');
  await click('拆分');
  expect(document.querySelectorAll('input[aria-label="本次数量"]')).toHaveLength(2);
  await click('移除');
  await filter('');
  await click('预览分组');
  expect(document.body.textContent).toContain('REQ-2');
  expect(document.body.textContent).toContain('20');
  await click('确认生成');
  const second = pushReceiptKey(user.id, { ...source, id: '100001' });
  expect(sessionStorage.getItem(key)).toContain('partial');
  expect(sessionStorage.getItem(second)).toContain('partial');
  expect(button('上一步')?.disabled).toBe(true);
  await click('按原请求重试');
  const calls = vi.mocked(billPushApi.batch).mock.calls;
  expect(calls[1]?.[0].parts.map((item) => item.id)).toEqual([summary.id, '100001']);
  expect(calls[1]?.[0]).toEqual(calls[2]?.[0]);
  expect(document.body.textContent).toContain('1 张原目标已删除或不可见');
  expect(sessionStorage.getItem(key)).toBeNull();
  expect(sessionStorage.getItem(second)).toBeNull();
  expect(document.body.textContent).toContain('EXP-1');
});
