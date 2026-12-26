// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { leave, travel } from '../design/__fixtures__/business';
import type { Business } from '../design/types';
import { BindingHistory } from './BindingHistory';
import { managementKeys } from './queryKeys';
import type { Binding, BindingChange } from './types';

const post = vi.hoisted(() => vi.fn());
vi.mock('@/api/request', () => ({ default: { post } }));
const business = {
  ...leave,
  conditionFields: { days: 'NUMBER' as const },
  conditionLabels: { days: '请假天数' },
};
const selected: Binding = {
  id: '101',
  name: '总部方案',
  businessType: business.key,
  definitionId: '11',
  releaseId: '12',
  orgId: '33',
  orgName: '总部',
  includeChildren: false,
  priority: 110,
  condition: '{"field":"days","operator":"GE","value":"3.000000000000000001"}',
  definitionName: '请假审批',
  publishedVersion: 2,
  enabled: false,
  version: 11,
};
const modified: BindingChange = {
  id: '20',
  revision: 11,
  operation: 'EDIT',
  actorId: '102',
  actorName: '李明',
  changeTime: '2026-05-01 12:00:00',
  before: {
    ...selected,
    condition: '',
    priority: 100,
    includeChildren: true,
    releaseId: '9',
    publishedVersion: 1,
  },
  after: selected,
};
let client: QueryClient;
let root: Root;
beforeEach(() => {
  installJsdomBrowserStubs();
  root = createRoot(document.createElement('div'));
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
});
afterEach(() => {
  act(() => root.unmount());
  client.clear();
  vi.resetAllMocks();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

async function openHistory(businesses: Business[] = [business]) {
  await act(async () => {
    root.render(
      <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
        <QueryClientProvider client={client}>
          <BindingHistory selected={selected} businesses={businesses} onClose={vi.fn()} />
        </QueryClientProvider>
      </ConfigProvider>,
    );
  });
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
}

it('按方案分页并按相邻修订显示版本、组织、精确条件和优先级差异', async () => {
  post.mockResolvedValueOnce({ data: { data: { total: 11, records: [modified] } } });
  await openHistory();
  expect(post).toHaveBeenCalledExactlyOnceWith('/workflow/process/management/history', {
    bindingId: selected.id,
    pageNum: 1,
    pageSize: 10,
  });
  const contents = document.body.textContent;
  expect(contents).toContain('方案标识 101');
  expect(contents).toContain('李明');
  expect(contents).toContain('请假审批 V1 → 请假审批 V2');
  expect(contents).toContain('总部（含下级） → 总部');
  expect(contents).toContain('100 → 110');
  expect(contents).toContain('无附加限制 → 单据 · 请假天数');
  expect(contents).toContain('3.000000000000000001');

  const earlier = { ...modified, id: '10', before: null, revision: 1, actorName: '王华' };
  post.mockResolvedValueOnce({ data: { data: { total: 11, records: [earlier] } } });
  await act(async () => {
    Array.from(document.querySelectorAll('a'))
      .find((item) => item.textContent === '2')!
      .click();
  });
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(post).toHaveBeenLastCalledWith('/workflow/process/management/history', {
    bindingId: selected.id,
    pageNum: 2,
    pageSize: 10,
  });
  expect(document.body.textContent).toContain('王华');
  expect(document.body.textContent).toContain('上次修订不可见');
  expect(document.body.textContent).not.toContain('请假审批 V1');
  expect(document.body.textContent).not.toContain('李明');
});

it('按启动规则区分字段与同名常量，字段重名时展示编码，属性排列不算变更', async () => {
  const trip: Business = {
    ...travel,
    conditionFields: { departure: 'TEXT', destination: 'TEXT', arrival: 'TEXT' },
    conditionLabels: { departure: '出发地', destination: '目的地', arrival: '目的地' },
  };
  const rule = { field: 'departure', operator: 'EQ', valueField: 'destination' };
  const before = { ...selected, businessType: trip.key, condition: JSON.stringify(rule) };
  const records = [
    { field: 'departure', operator: 'EQ', value: '单据 · 目的地' },
    { ...rule, valueField: 'arrival' },
    { operator: 'EQ', valueField: 'destination', field: 'departure' },
    { logic: 'OR', rules: [rule] },
  ].map((condition, index) => ({
    ...modified,
    id: String(index),
    before,
    after: { ...before, condition: JSON.stringify(condition) },
  }));
  post.mockResolvedValueOnce({ data: { data: { total: records.length, records } } });
  await openHistory([trip]);
  const contents = document.body.textContent!;
  expect(contents).toContain('单据 · 目的地 → 单据 · 出发地 等于 “单据 · 目的地”');
  expect(contents).toContain(
    '（departure 等于 destination） → 单据 · 出发地 等于 单据 · 目的地（departure 等于 arrival）',
  );
  expect(contents.match(/方案内容未变化/g)).toHaveLength(1);
  expect(contents).toContain('条件结构已修改');
});

it('方案访问被拒后撤下缓存的变更记录', async () => {
  post.mockResolvedValueOnce({ data: { data: { total: 1, records: [modified] } } });
  await openHistory();
  expect(document.body.textContent).toContain('李明');
  post.mockRejectedValueOnce(
    new ApiError({ source: 'HTTP', httpStatus: 403, message: '内部响应' }),
  );
  await act(async () => {
    await client.invalidateQueries({ queryKey: managementKeys.all });
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(document.body.textContent).toContain('HTTP 403');
  expect(document.body.textContent).not.toContain('内部响应');
  expect(document.body.textContent).not.toContain('李明');
});
