// @vitest-environment jsdom
import { act, type ReactElement } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { parseBeijingTime } from '@/domain/common/component/beijingTime';
import type { ListFilterCondition } from '@/domain/common/page/list/listQuery';
import ListTableShell from '@/domain/common/page/list/ListTableShell';
import JobListPage from './scheduler/job/JobListPage';
import ExecutionListPage from './scheduler/execution/ExecutionListPage';
import SqlLogPage from './monitor/sql/SqlLogPage';
import ScriptLogPage from './monitor/script/ScriptLogPage';
import LoginLogPage from './monitor/loginLog/LoginLogPage';
import OperateLogPage from './monitor/operateLog/OperateLogPage';

interface SelectControl {
  options: { value: string | boolean; label: string }[];
  value: unknown;
  onChange: (values: unknown[]) => void;
}
interface RangeControl {
  showTime: boolean;
  onChange: (dates: unknown[] | null) => void;
}

const mocks = vi.hoisted(() => ({
  list: vi.fn(),
  range: vi.fn((_props: RangeControl) => null),
  select: vi.fn((_props: SelectControl) => null),
}));
vi.mock('./scheduler/job/api', () => ({
  jobApi: { listPage: mocks.list, catalog: async () => [] },
}));
vi.mock('./scheduler/execution/api', () => ({
  executionApi: { listPage: mocks.list, catalog: async () => [] },
}));
vi.mock('./monitor/sql/api', () => ({ sqlApi: { listPage: mocks.list } }));
vi.mock('./monitor/script/api', () => ({ scriptApi: { logListPage: mocks.list } }));
vi.mock('./monitor/loginLog/api', () => ({ loginLogApi: { listPage: mocks.list } }));
vi.mock('./monitor/operateLog/api', () => ({ operateLogApi: { listPage: mocks.list } }));
vi.mock('@/api/user', () => ({ getCurrentPermissions: async () => [] }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({}),
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));
vi.mock('@/domain/common/page/command/PageActionBar', () => ({ PageActionBar: () => null }));
// 保留列表和表头的实际组合、筛选回调和查询，仅替换表格布局、输入控件和远程请求。
vi.mock('@/domain/common/page/list/ListTableShell', () => ({ default: vi.fn(() => null) }));
vi.mock('antd', async (importOriginal) => ({
  ...(await importOriginal<typeof import('antd')>()),
  Select: mocks.select,
}));
vi.mock('@/domain/common/component/BeijingDatePicker', () => ({
  BeijingDatePicker: { RangePicker: mocks.range },
}));

let container: HTMLDivElement;
let root: Root;
let client: QueryClient;
beforeEach(() => {
  vi.clearAllMocks();
  // UTC 仍是上一年，确保默认范围按北京时间跨年计算。
  vi.useFakeTimers({ toFake: ['Date'] });
  vi.setSystemTime(new Date('2026-12-31T16:00:00Z'));
  installJsdomBrowserStubs();
  container = document.createElement('div');
  root = createRoot(container);
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  mocks.list.mockResolvedValue({ records: [], total: 46 });
});
afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  vi.useRealTimers();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

const shell = () => vi.mocked(ListTableShell).mock.lastCall![0];
const request = () => mocks.list.mock.lastCall![0];
const applied = (): ListFilterCondition[] => JSON.parse(request().filters ?? '[]');
const executionRange: ListFilterCondition = {
  field: 'startTime',
  type: 'date',
  operator: 'BETWEEN',
  values: ['2026-12-03', '2027-01-01'],
};
interface Column {
  dataIndex: string;
  filteredValue: string[] | null;
  filterDropdown: (props: {
    confirm: () => void;
  }) => ReactElement<{ onConfirm: (condition: ListFilterCondition) => void }>;
}
function column(field: string) {
  const table = shell().table as ReactElement<{ columns: Column[] }>;
  return table.props.columns.find((item) => item.dataIndex === field)!;
}
async function header(condition: ListFilterCondition) {
  await act(async () =>
    column(condition.field).filterDropdown({ confirm: vi.fn() }).props.onConfirm(condition),
  );
}

const cases = [
  { Page: JobListPage, field: 'status', first: 'ENABLED', next: 'PAUSED' },
  { Page: ExecutionListPage, field: 'status', first: 'RUNNING', next: 'UNKNOWN' },
  { Page: SqlLogPage, field: 'resultType', first: 'QUERY', next: 'ERROR' },
  { Page: ScriptLogPage, field: 'executeStatus', first: 'SUCCESS', next: 'TIMEOUT' },
  { Page: ScriptLogPage, field: 'transactionMode', first: 'ATOMIC', next: 'NON_ATOMIC' },
  { Page: LoginLogPage, field: 'eventType', first: 'LOGIN_FAILURE', next: 'LOGIN_SUCCESS' },
  { Page: OperateLogPage, field: 'success', first: true, next: false },
];

async function render(Page: typeof JobListPage) {
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <Page appNumber="sys" componentKey="test" tabKey="test" title="列表" active />
      </QueryClientProvider>,
    ),
  );
  await act(async () =>
    container.querySelector<HTMLButtonElement>('.sm-list-filter-toggle')!.click(),
  );
}

it.each(cases)(
  '展开筛选 $first 和表头 $next 始终替换同一条件',
  async ({ Page, field, first, next }) => {
    await render(Page);
    const defaults = Page === ExecutionListPage ? [executionRange] : [];
    const control = () =>
      mocks.select.mock.calls
        .map(([props]) => props)
        .findLast((props) => props.options.some((item) => item.value === first));
    if (next === 'UNKNOWN')
      expect(control()?.options).toContainEqual({ value: 'UNKNOWN', label: '结果未知' });
    if (next === 'TIMEOUT')
      expect(control()?.options).toContainEqual({ value: 'TIMEOUT', label: '超时' });
    await act(async () => control()!.onChange([first]));
    const type = typeof first === 'boolean' ? 'boolean' : 'enum';
    const condition: ListFilterCondition = { field, type, operator: 'IN', values: [first] };
    expect(applied()).toEqual([...defaults, condition]);
    expect(column(field).filteredValue).toEqual([JSON.stringify(condition)]);
    await header({ ...condition, values: [next] });
    expect(control()?.value).toEqual([next]);
    expect(applied()).toEqual([...defaults, { ...condition, values: [next] }]);
    expect(request()[field]).toBeUndefined();
    expect(request().status).toBeUndefined();
    await act(async () => control()!.onChange([]));
    expect(applied()).toEqual(defaults);
    expect(column(field).filteredValue).toBeNull();
  },
);

it('执行实例默认查询北京近 30 个自然日，清空后允许查全部在线记录', async () => {
  await render(ExecutionListPage);
  expect(applied()).toEqual([executionRange]);
  await act(async () => shell().onPageChange!(2, 20));
  expect(applied()).toEqual([executionRange]);
  await act(async () => mocks.range.mock.lastCall![0].onChange(null));
  expect(request().pageNum).toBe(1);
  expect(applied()).toEqual([]);
  expect(column('startTime').filteredValue).toBeNull();
});

it.each([
  { Page: LoginLogPage, startField: 'beginTime' },
  { Page: OperateLogPage, startField: 'beginTime' },
  { Page: ScriptLogPage, startField: 'startTime' },
  { Page: SqlLogPage, startField: 'startTime' },
])(
  '$startField 秒级范围与表头日期互斥，归档后保留范围回到有效末页',
  async ({ Page, startField }) => {
    await render(Page);
    expect(request()).toMatchObject({
      [startField]: '2026-12-03 00:00:00',
      endTime: '2027-01-01 23:59:59',
    });
    await act(async () => mocks.range.mock.lastCall![0].onChange(null));
    expect(request()[startField]).toBeUndefined();
    expect(request().endTime).toBeUndefined();
    expect(applied()).toEqual([]);
    const precise = async () => {
      const [control] = mocks.range.mock.lastCall!;
      expect(control.showTime).toBe(true);
      await act(async () =>
        control.onChange([
          parseBeijingTime('2026-08-01 11:22:33'),
          parseBeijingTime('2026-08-02 12:34:56'),
        ]),
      );
    };
    await precise();
    const today: ListFilterCondition = { field: 'createTime', type: 'date', operator: 'TODAY' };
    await header(today);
    expect(request()[startField]).toBeUndefined();
    expect(request().endTime).toBeUndefined();
    expect(applied()).toEqual([today]);
    await precise();
    expect(applied()).toEqual([]);
    await act(async () => shell().onPageChange!(3, 20));
    expect(request().pageNum).toBe(3);
    mocks.list.mockResolvedValue({ records: [], total: 21 });
    await act(async () => {
      await client.invalidateQueries();
    });
    await vi.waitFor(async () => {
      await act(async () => new Promise<void>((resolve) => setTimeout(resolve, 0)));
      expect(request()).toMatchObject({
        pageNum: 2,
        [startField]: '2026-08-01 11:22:33',
        endTime: '2026-08-02 12:34:56',
      });
    });
  },
);
