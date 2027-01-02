// @vitest-environment jsdom
import { act, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { beforeEach, afterEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { ApiError } from '@/api/ApiError';
import { ScriptTrial } from '../design/ScriptTrial';
import { designKeys } from '../design/queryKeys';
import type { Business, FlowModel, FlowNode } from '../design/types';
import { MatchSimulation } from './MatchSimulation';
import { managementKeys } from './queryKeys';
import type { Binding } from './types';
import { leave, travel as travelBusiness } from '../design/__fixtures__/business';

const request = vi.hoisted(() => ({ post: vi.fn(), get: vi.fn() }));
vi.mock('@/api/request', () => ({ default: request }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ fromError: vi.fn() }),
}));
vi.mock('@/domain/sys/base/org/refSelector/useAvailableOrgRefSelector', () => ({
  useAvailableOrgRefSelector: (modalTitle: string) => ({ modalTitle }),
}));
vi.mock('@/domain/common/component/RefSelector', () => ({
  default: ({ disabled, modalTitle }: { disabled: boolean; modalTitle: string }) => (
    <button disabled={disabled}>
      {modalTitle === '选择单据所属组织' ? '切换组织' : modalTitle}
    </button>
  ),
}));
vi.mock('@/stores/user', () => ({
  selectIsAdministrator: () => false,
  useUserStore: (selector: (state: object) => unknown) =>
    selector({
      userInfo: { currentOrgId: '20', currentOrgName: '申请部门' },
    }),
}));

const business: Business = {
  ...leave,
  name: '请假单',
  conditionFields: { days: 'NUMBER' },
  conditionLabels: { days: '请假天数' },
};
const selected: Binding = {
  id: '101',
  name: '总部请假',
  businessType: business.key,
  definitionId: '11',
  releaseId: '12',
  orgId: '33',
  includeChildren: false,
  priority: 100,
  condition: '',
  definitionName: '请假审批',
  publishedVersion: 2,
  enabled: true,
  version: 1,
};
let client: QueryClient;
let root: Root;
beforeEach(() => {
  installJsdomBrowserStubs();
  root = createRoot(document.createElement('div'));
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  client.setQueryData(designKeys.businesses, [business]);
});
afterEach(() => {
  act(() => root.unmount());
  client.clear();
  vi.resetAllMocks();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});
function render(contents: ReactNode) {
  act(() =>
    root.render(
      <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
        <QueryClientProvider client={client}>{contents}</QueryClientProvider>
      </ConfigProvider>,
    ),
  );
}
function input(value: string, selector = 'input[placeholder="输入数值"]') {
  const field = document.querySelector<HTMLInputElement>(selector)!;
  act(() => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(field, value);
    field.dispatchEvent(new Event('input', { bubbles: true }));
  });
}
function button(label: string) {
  return Array.from(document.querySelectorAll('button')).find(
    (item) => item.textContent?.replace(/\s/g, '') === label,
  )!;
}
async function run(label: string) {
  await act(async () => {
    button(label).click();
    await Promise.resolve();
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
}
it('单据目录被拒后停止使用缓存值，隐藏底层错误并支持重试', async () => {
  const error = new ApiError({ source: 'HTTP', httpStatus: 403, message: '内部响应' });
  request.get.mockRejectedValueOnce(error).mockResolvedValueOnce({ data: { data: [business] } });
  render(<MatchSimulation selected={selected} onClose={vi.fn()} />);
  expect(button('检查匹配').disabled).toBe(false);
  await act(async () => {
    await client.invalidateQueries({ queryKey: designKeys.businesses });
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(document.body.textContent).toContain('HTTP 403');
  expect(document.body.textContent).not.toContain('内部响应');
  expect(document.body.textContent).not.toContain('请假天数');
  expect(button('检查匹配').disabled).toBe(true);
  await run('重试');
  expect(button('检查匹配').disabled).toBe(false);
  expect(document.body.textContent).toContain('请假天数');
});
it('隐藏业务仅按预填方案详情取字段，仍按当前组织试算；改选后不再保留隐藏业务', async () => {
  client.setQueryData(designKeys.businesses, [travelBusiness]);
  request.post
    .mockResolvedValueOnce({
      data: { data: { id: selected.id, boundBusiness: { ...business, directoryHidden: true } } },
    })
    .mockResolvedValueOnce({ data: { data: { matched: false, reason: '未命中' } } });
  render(<MatchSimulation selected={selected} onClose={vi.fn()} />);
  await vi.waitFor(async () => {
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
    expect(button('检查匹配').disabled).toBe(false);
  });
  expect(request.post).toHaveBeenCalledExactlyOnceWith('/workflow/process/management/detail', {
    id: selected.id,
  });
  expect(document.body.textContent).toContain('请假单（目录已隐藏）');
  expect(button('切换组织').disabled).toBe(true);
  input('3');
  await run('检查匹配');
  expect(request.post).toHaveBeenLastCalledWith('/workflow/process/management/simulate', {
    businessType: business.key,
    orgId: '20',
    variables: { days: '3' },
  });
  await run('改选单据');
  expect(button('检查匹配').disabled).toBe(true);
  expect(document.body.textContent).not.toContain('请假天数');
  expect(request.post).toHaveBeenCalledTimes(2);
});

it('方案详情被拒后撤下隐藏业务字段，不能继续按缓存试算', async () => {
  client.setQueryData(designKeys.businesses, []);
  client.setQueryData(managementKeys.detail(selected.id), {
    id: selected.id,
    boundBusiness: { ...business, directoryHidden: true },
  });
  request.post.mockRejectedValueOnce(
    new ApiError({ source: 'HTTP', httpStatus: 403, message: '内部响应' }),
  );
  render(<MatchSimulation selected={selected} onClose={vi.fn()} />);
  expect(button('检查匹配').disabled).toBe(false);
  await act(async () => {
    await client.invalidateQueries({ queryKey: managementKeys.detail(selected.id) });
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(button('检查匹配').disabled).toBe(true);
  expect(document.body.textContent).toContain('HTTP 403');
  expect(document.body.textContent).not.toContain('内部响应');
  expect(document.body.textContent).not.toContain('请假天数');
});

it('单据未预填或预填方案已改绑时不借用其他业务的字段', () => {
  client.setQueryData(designKeys.businesses, []);
  client.setQueryData(managementKeys.detail(selected.id), {
    id: selected.id,
    boundBusiness: travelBusiness,
  });
  render(<MatchSimulation onClose={vi.fn()} />);
  expect(button('检查匹配').disabled).toBe(true);
  expect(request.post).not.toHaveBeenCalled();
  render(<MatchSimulation key="changed" selected={selected} onClose={vi.fn()} />);
  expect(document.body.textContent).toContain('原方案绑定的业务已不可用');
  expect(document.body.textContent).not.toContain(travelBusiness.name);
  expect(button('检查匹配').disabled).toBe(true);
});

it('试算按选中节点传样例，输出为纯文本，输入变化即清空结果，全程不写模型或调用业务服务', async () => {
  const node: FlowNode = {
    id: 'script',
    name: '判断天数',
    type: 'script',
    x: 0,
    y: 0,
    script: 'return variables.days > 3;',
    service: 'createExpense',
  };
  const model: FlowModel = {
    schemaVersion: 2,
    nodes: [node],
    edges: [],
    variables: [{ key: 'limit', name: '天数门槛', type: 'NUMBER', defaultValue: '3' }],
  };
  const initial = JSON.stringify(model);
  request.post.mockResolvedValue({ data: { data: { result: '<span>试算结果</span>' } } });
  render(<ScriptTrial business={business} model={model} node={node} onClose={vi.fn()} />);
  input('4');
  await run('开始试算');
  expect(request.post).toHaveBeenCalledExactlyOnceWith('/workflow/process/design/tryScript', {
    businessType: business.key,
    nodeId: node.id,
    model: initial,
    variables: { days: '4' },
  });
  expect(document.querySelector('pre')?.textContent).toBe('<span>试算结果</span>');
  expect(document.querySelector('pre span')).toBeNull();
  input('');
  expect(document.querySelector('pre')).toBeNull();
  expect(JSON.stringify(model)).toBe(initial);
});
it('模拟匹配按字段提示选择枚举标签并提交编码，清空后不再传该样例', async () => {
  const source: Business = {
    ...business,
    conditionFields: { leaveType: 'TEXT', billId: 'TEXT' },
    conditionLabels: { leaveType: '请假类型', billId: '单据ID' },
    fieldHints: {
      leaveType: { kind: 'ENUM', options: [{ label: '年假', value: 'ANNUAL', disabled: false }] },
      billId: { kind: 'REFERENCE', options: [] },
    },
  };
  client.setQueryData(designKeys.businesses, [source]);
  request.post.mockResolvedValue({ data: { data: { matched: false, reason: '未命中' } } });
  render(<MatchSimulation selected={selected} onClose={vi.fn()} />);
  expect(document.querySelector('[aria-label="请填写当前环境的本地 ID"]')).not.toBeNull();
  const select = document.querySelector<HTMLInputElement>('input[aria-label="单据 · 请假类型"]')!;
  await act(async () => {
    select.dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
  });
  await act(async () => document.querySelector<HTMLElement>('[title="年假"]')!.click());
  await run('检查匹配');
  expect(request.post).toHaveBeenLastCalledWith('/workflow/process/management/simulate', {
    businessType: business.key,
    orgId: '20',
    variables: { leaveType: 'ANNUAL' },
  });
  act(() => document.querySelector<HTMLElement>('[aria-label="清空单据 · 请假类型"]')!.click());
  await run('检查匹配');
  expect(request.post).toHaveBeenLastCalledWith('/workflow/process/management/simulate', {
    businessType: business.key,
    orgId: '20',
    variables: {},
  });
});

it('普通用户仅用当前组织模拟，覆盖无权查看上级详情、最高优先级冲突和实际命中版本', async () => {
  request.post
    .mockResolvedValueOnce({ data: { data: { matched: true, reason: '已匹配上级方案' } } })
    .mockResolvedValueOnce({ data: { data: { matched: false, reason: '最高优先级冲突' } } })
    .mockResolvedValueOnce({
      data: { data: { matched: true, reason: '已匹配', binding: selected } },
    });
  render(<MatchSimulation selected={selected} onClose={vi.fn()} />);
  expect(button('切换组织').disabled).toBe(true);
  input('2');
  await run('检查匹配');
  expect(request.post).toHaveBeenCalledExactlyOnceWith('/workflow/process/management/simulate', {
    businessType: business.key,
    orgId: '20',
    variables: { days: '2' },
  });
  expect(document.body.textContent).toContain('已匹配上级方案');
  expect(document.body.textContent).not.toContain('总部请假');
  input('5');
  expect(document.body.textContent).not.toContain('已匹配上级方案');
  await run('检查匹配');
  expect(document.body.textContent).toContain('最高优先级冲突');
  input('');
  await run('检查匹配');
  expect(request.post).toHaveBeenLastCalledWith('/workflow/process/management/simulate', {
    businessType: business.key,
    orgId: '20',
    variables: {},
  });
  expect(document.body.textContent).toContain('请假审批 V2');
});

it('方案模拟逐行传递明细，移除一行不会串改另一行的费用项目和金额', async () => {
  const travel: Business = {
    ...travelBusiness,
    conditionFields: {},
    detailFields: { entries: { item: 'TEXT', amount: 'NUMBER' } },
    detailLabels: { entries: '费用', 'entries.item': '项目', 'entries.amount': '金额' },
  };
  client.setQueryData(designKeys.businesses, [travel]);
  request.post.mockResolvedValue({ data: { data: { matched: false, reason: '未命中' } } });
  render(
    <MatchSimulation selected={{ ...selected, businessType: travel.key }} onClose={vi.fn()} />,
  );
  act(() => button('新增明细行').click());
  input('交通', 'input[aria-label="费用第1行项目"]');
  input('100.50', 'input[aria-label="费用第1行金额"]');
  act(() => button('新增明细行').click());
  input('住宿', 'input[aria-label="费用第2行项目"]');
  input('300', 'input[aria-label="费用第2行金额"]');
  await run('检查匹配');
  expect(JSON.parse(request.post.mock.lastCall![1].variables.entries)).toEqual([
    { item: '交通', amount: '100.50' },
    { item: '住宿', amount: '300' },
  ]);
  act(() => document.querySelector<HTMLInputElement>('input[aria-label="费用第1行项目"]')!.click());
  act(() => button('删除选中行').click());
  await run('检查匹配');
  expect(JSON.parse(request.post.mock.lastCall![1].variables.entries)).toEqual([
    { item: '住宿', amount: '300' },
  ]);
  input('', 'input[aria-label="费用第1行金额"]');
  await run('检查匹配');
  expect(JSON.parse(request.post.mock.lastCall![1].variables.entries)).toEqual([{ item: '住宿' }]);
});
