// @vitest-environment jsdom
import { act, useState } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { OperationConfirmProvider } from '@/domain/common/component/OperationConfirmProvider';
import { designApi } from './api';
import { Properties } from './Properties';
import { checkDraft, createNode, newDraft } from './model';
import type { Business, Draft } from './types';
import { expenseService, intervalService, leave, travel } from './__fixtures__/business';

vi.mock('@/api/request', () => ({ default: { post: vi.fn() } }));
vi.mock('@/stores/user', () => ({
  selectIsAdministrator: () => true,
  useUserStore: () => true,
}));
vi.mock('@/domain/common/component/script/ScriptEditor', () => ({ default: () => null }));

let host: HTMLDivElement;
let root: Root;
let client: QueryClient;

beforeEach(() => {
  installJsdomBrowserStubs();
  host = document.createElement('div');
  root = createRoot(host);
  client = new QueryClient();
});
afterEach(() => {
  act(() => root.unmount());
  client.clear();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

function render(initial: Draft, selected?: string, disabled = false, businesses: Business[] = []) {
  let latest = initial;
  function Panel() {
    const [draft, setDraft] = useState(initial);
    const [target, setTarget] = useState(selected);
    return (
      <ConfigProvider
        componentDisabled={disabled}
        theme={{ zeroRuntime: true, token: { motion: false } }}
        button={{ autoInsertSpace: false }}
      >
        <OperationConfirmProvider>
          <Properties
            key={target ?? 'flow'}
            selected={target}
            draft={draft}
            disabled={disabled}
            lockedBusiness={false}
            businesses={businesses}
            onChange={(next) => {
              latest = next;
              setDraft(next);
            }}
            onSelect={setTarget}
          />
        </OperationConfirmProvider>
      </ConfigProvider>
    );
  }
  act(() =>
    root.render(
      <QueryClientProvider client={client}>
        <Panel />
      </QueryClientProvider>,
    ),
  );
  return () => latest;
}

function click(label: string, parent: ParentNode = host) {
  const item = Array.from(parent.querySelectorAll<HTMLElement>('button,[role="tab"]')).find(
    (element) => element.textContent === label,
  );
  act(() => item!.click());
}

function input(label: string, parent: ParentNode = host) {
  return parent.querySelector<HTMLInputElement>('input[aria-label="' + label + '"]')!;
}
function fill(field: HTMLInputElement, value: string) {
  act(() => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(field, value);
    field.dispatchEvent(new Event('input', { bubbles: true }));
  });
}

it('流程变量表支持在属性栏新增，在展开表格中补充字段后同步回显', () => {
  render(newDraft());
  expect(host.textContent).toContain('流程信息');
  click('流程变量');
  click('新增变量');
  fill(input('变量编码'), 'reviewers');
  act(() => input('可用于通知').click());
  click('展开表格');
  expect(input('变量编码', document).value).toBe('reviewers');
  expect(input('可用于通知', document).checked).toBe(true);
  fill(input('变量名称', document), '会审人员');
  fill(input('变量默认值', document), '101,102');
  click('关闭', document);
  expect(input('变量名称').value).toBe('会审人员');
  expect(input('变量默认值').value).toBe('101,102');
});

it('人员变量不可勾选通知，已有勾选可取消，改名为人员变量时撤下通知许可', () => {
  const draft = newDraft();
  draft.model.nodes[1]!.participantVariable = 'manager';
  draft.model.variables = [{ key: 'manager', name: '经理', type: 'TEXT', allowNotice: true }];
  render(draft);
  click('流程变量');
  const checkbox = () => input('可用于通知');
  expect(checkbox().checked).toBe(true);
  act(() => checkbox().click());
  expect(checkbox().checked).toBe(false);
  expect(checkbox().disabled).toBe(true);
  fill(input('变量编码'), 'memo');
  act(() => checkbox().click());
  expect(checkbox().checked).toBe(true);
  fill(input('变量编码'), 'manager');
  expect(checkbox().checked).toBe(false);
  expect(checkbox().disabled).toBe(true);
});

it('已允许通知的变量改用作审批人时只撤下对应许可，保留模板正文待核对', async () => {
  const draft = { ...newDraft(), code: 'LEAVE', name: '请假', businessType: leave.key };
  const approval = draft.model.nodes[1]!;
  approval.enterMessageTemplate = true;
  approval.enterMessage = '经理：${manager}';
  draft.model.variables = [
    { key: 'manager', name: '部门经理', type: 'TEXT', allowNotice: true },
    { key: 'memo', name: '申请内容', type: 'TEXT', allowNotice: true },
  ];
  const current = render(draft, approval.id);
  click('参与人');
  await act(async () => {
    input('人员变量').dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
  });
  const option = document.querySelector<HTMLElement>('[title="部门经理"]')!;
  act(() => option.click());
  expect(current().model.nodes[1]).toMatchObject({
    participantVariable: 'manager',
    enterMessage: '经理：${manager}',
  });
  expect(current().model.variables?.map((item) => !!item.allowNotice)).toEqual([false, true]);
  expect(checkDraft(current(), leave)).toMatchObject({
    id: approval.id,
    message: expect.stringContaining('人员变量：manager'),
  });
});

it('独立消息可在选区插入变量，关闭模板后保留正文', async () => {
  const draft = newDraft();
  draft.model.variables = [
    { key: 'count', name: '请假天数', type: 'NUMBER', allowNotice: true },
    { key: 'privateValue', name: '内部说明', type: 'TEXT' },
  ];
  const node = createNode('message', { x: 10, y: 20 });
  node.message = '请假几天';
  draft.model.nodes.push(node);
  render(draft, node.id);
  expect(input('消息正文插入变量')).toBeNull();
  act(() => input('消息正文启用变量').click());
  const body = host.querySelector<HTMLTextAreaElement>('textarea[aria-label="消息正文"]')!;
  expect(host.textContent).toContain('无权查看单据');
  body.setSelectionRange(2, 3);
  await act(async () => {
    input('消息正文插入变量').dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
  });
  expect(document.body.textContent).not.toContain('内部说明');
  const item = document.querySelector<HTMLElement>('[title="请假天数 · count"]')!;
  act(() => item.click());
  expect(body.value).toBe('请假${count}天');
  expect([body.selectionStart, body.selectionEnd]).toEqual([10, 10]);
  act(() => input('消息正文启用变量').click());
  expect(input('消息正文插入变量')).toBeNull();
  expect(body.value).toBe('请假${count}天');
});

it('只读版本允许展开变量表和查看脚本参考，禁止更改变量和脚本试算', async () => {
  const draft = newDraft();
  draft.model.variables = [{ key: 'daysOff', name: '请假天数', type: 'NUMBER' }];
  render(draft, undefined, true);
  click('流程变量');
  click('展开表格');
  expect(document.body.textContent).toContain('请假天数');
  expect(document.body.textContent).not.toContain('新增变量');
  expect(input('变量编码', document)).toBeNull();
  click('关闭', document);
  const script = createNode('script', { x: 10, y: 20 });
  draft.model.nodes.push(script);
  await act(async () => render(draft, script.id, true));
  expect(host.textContent).not.toContain('脚本试算');
  click('脚本参考');
  expect(document.body.textContent).toContain('variables["daysOff"]');
  expect(document.body.textContent).toContain('选择业务单据后');
  click('脚本示例', document);
  expect(document.body.textContent).toContain('指定多人审批');
});

it('审批节点按参与人、节点控制、消息通知分类，能从分支走向跳到连线并修改显示文字', () => {
  const draft = newDraft();
  const node = draft.model.nodes.find((item) => item.type === 'approval')!;
  const edge = draft.model.edges.find((item) => item.source === node.id)!;
  edge.label = '审批通过';
  edge.condition = { logic: 'AND', rules: [{ field: 'days', operator: 'GT', value: '3' }] };
  render(draft, node.id);
  expect(host.textContent).toContain('参与人');
  click('消息通知');
  expect(host.querySelectorAll('textarea')).toHaveLength(2);
  act(() => input('进入节点时启用变量').click());
  expect(input('进入节点时插入变量')).not.toBeNull();
  expect(input('离开节点时插入变量')).toBeNull();
  click('节点控制');
  expect(host.textContent).toContain('首人决定');
  click('优先级 1 · 审批通过 → 结束');
  expect(input('条件规则').value).toBe('审批通过');
  fill(input('显示文字'), '三日以上');
  expect(input('条件规则').value).toBe('三日以上');
});
it('脚本参考按当前单据和草稿列出所有读取路径，并说明如何调用已授权服务', async () => {
  const business: Business = {
    ...travel,
    services: [expenseService],
    conditionFields: { estimatedAmount: 'NUMBER', departure: 'TEXT', destination: 'TEXT' },
    conditionLabels: { estimatedAmount: '预计费用合计' },
    detailFields: { entries: { item: 'TEXT', amount: 'NUMBER', costDate: 'TEXT' } },
    detailLabels: { entries: '预计费用明细', 'entries.amount': '预计金额' },
  };
  const draft = newDraft();
  draft.businessType = business.key;
  draft.model.variables = [
    { key: 'total', name: '合计', type: 'NUMBER', source: 'estimatedAmount' },
    { key: 'reviewers', name: '审批人', type: 'TEXT' },
  ];
  const script = createNode('script', { x: 10, y: 20 });
  script.service = 'createExpense';
  draft.model.nodes.push(script);
  await act(async () => render(draft, script.id, false, [business, leave]));
  click('脚本参考');
  const dialog = document.querySelector<HTMLElement>('[role="dialog"]')!;
  expect(
    Array.from(dialog.querySelectorAll('.sm-wf-script-expression'), (item) => item.textContent),
  ).toEqual([
    'variables',
    'variables["estimatedAmount"]',
    'variables["departure"]',
    'variables["destination"]',
    'variables["entries"]',
    'variables["entries"][0]?.["item"]',
    'variables["entries"][0]?.["amount"]',
    'variables["entries"][0]?.["costDate"]',
    'variables["total"]',
    'variables["reviewers"]',
  ]);
  expect(dialog.textContent).toContain('预计金额');
  click('业务服务', dialog);
  expect(dialog.textContent).toContain('当前节点已选择');
  expect(dialog.textContent).toContain('createExpense');
  expect(dialog.textContent).toContain('return true;');
  expect(dialog.textContent).toContain('不调用业务服务');
  expect(dialog.textContent).toContain('WorkflowBusiness.executeService');
  click('脚本示例', dialog);
  expect(dialog.textContent).toContain('return variables["entries"].length;');
  expect(dialog.textContent).toContain('const amount = variables["estimatedAmount"]');
});

it('自动节点按当前单据弹框选择业务服务，显示名称并保存编码', async () => {
  const draft = newDraft();
  draft.businessType = travel.key;
  const node = createNode('service', { x: 10, y: 20 });
  draft.model.nodes.push(node);
  const business = {
    ...travel,
    conditionFields: { billId: 'TEXT' as const },
    conditionLabels: { billId: '单据 ID' },
    services: [{ ...expenseService, revision: '2' }],
    directoryHidden: true,
    boundDefinitionId: '20',
  };
  const query = vi.spyOn(designApi, 'servicePage').mockResolvedValue({
    pageNum: 1,
    pageSize: 10,
    total: 1,
    records: business.services,
  });
  const latest = render(draft, node.id, false, [business]);
  const trigger = host.querySelector<HTMLButtonElement>('[aria-label="选择业务服务"]')!;
  await act(async () => trigger.click());
  const row = await vi.waitFor(() => {
    const candidate = document.querySelector<HTMLElement>(
      '[role="dialog"] tr[data-row-key="travel:createExpense"]',
    );
    expect(candidate?.textContent).toContain('生成差旅报销草稿');
    return candidate!;
  });
  expect(query).toHaveBeenCalledWith(
    expect.objectContaining({ businessType: travel.key, definitionId: '20' }),
  );
  const dialog = document.querySelector<HTMLElement>('[role="dialog"]')!;
  expect(dialog.textContent).toContain('全部业务服务');
  expect(dialog.textContent).toContain('示例领域');
  expect(row.textContent).toContain('出差申请');
  expect(row.textContent).toContain('单据私有');
  expect(row.textContent).toContain('V2');
  const branch = Array.from(dialog.querySelectorAll('span')).find(
    (element) => element.textContent === travel.appName,
  );
  await act(async () => branch!.click());
  await vi.waitFor(() =>
    expect(query).toHaveBeenCalledWith(
      expect.objectContaining({ businessType: travel.key, businessTypes: [travel.key] }),
    ),
  );
  const filtered = await vi.waitFor(() => {
    const selected = dialog.querySelector<HTMLElement>('[data-row-key="travel:createExpense"]');
    expect(selected).not.toBeNull();
    return selected!;
  });
  await act(async () => {
    filtered.dispatchEvent(new MouseEvent('dblclick', { bubbles: true }));
  });
  expect(latest().model.nodes.find((item) => item.id === node.id)?.service).toBe(
    expenseService.key,
  );
  expect(trigger.parentElement!.querySelector('input')?.value).toBe('生成差旅报销草稿');
  expect(host.textContent).toContain('业务服务 · V2');
  expect(host.textContent).toContain('输入参数');
  expect(host.textContent).toContain('输出参数');
  fill(input('出差申请 ID固定值'), '1234567890123456789');
  expect(latest().model.nodes.at(-1)?.serviceInputs).toEqual({
    travelId: { value: '1234567890123456789' },
  });
  await choose('出差申请 ID取值方式', '字段/变量');
  await choose('出差申请 ID绑定变量', '单据 · 单据 ID · billId');
  expect(latest().model.nodes.at(-1)?.serviceInputs).toEqual({
    travelId: { variable: 'billId' },
  });
});

async function choose(label: string, title: string) {
  await act(async () => {
    input(label).dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
  });
  const option = document.querySelector<HTMLElement>('[title="' + title + '"]')!;
  await act(async () => option.click());
}

it('配置跨单据公开服务，切换参数来源并将返回值绑定到同类型流程变量', async () => {
  const draft = newDraft();
  draft.businessType = leave.key;
  draft.model.variables = [
    { key: 'start', name: '起始日', type: 'TEXT' },
    { key: 'count', name: '总天数', type: 'NUMBER' },
  ];
  const node = createNode('service', { x: 0, y: 0 });
  node.service = intervalService.key;
  draft.model.nodes.push(node);
  const latest = render(draft, node.id, false, [{ ...leave, services: [intervalService] }]);
  fill(input('开始日期固定值'), '2026-12-01');
  await choose('开始日期取值方式', '字段/变量');
  expect(input('开始日期固定值')).toBeNull();
  await choose('开始日期绑定变量', '变量 · 起始日 · start');
  fill(input('结束日期固定值'), '2026-12-24');
  await choose('相差天数接收变量', '总天数 · count');
  expect(latest().model.nodes.at(-1)).toMatchObject({
    service: intervalService.key,
    serviceInputs: { startDate: { variable: 'start' }, endDate: { value: '2026-12-24' } },
    serviceOutput: 'count',
  });
  act(() => host.querySelector<HTMLButtonElement>('[aria-label="清空选择"]')!.click());
  const cleared = latest().model.nodes.at(-1)!;
  expect(cleared.service).toBeUndefined();
  expect(cleared.serviceInputs).toBeUndefined();
  expect(cleared.serviceOutput).toBeUndefined();
  expect(host.textContent).not.toContain('输入参数');
});

it('旧版服务只在原单据下按名称回显，只读时不可改动参数', async () => {
  const draft = newDraft();
  draft.businessType = travel.key;
  const node = createNode('service', { x: 0, y: 0 });
  node.service = expenseService.code;
  draft.model.nodes.push(node);
  const latest = render(draft, node.id, true, [{ ...travel, services: [expenseService] }]);
  const trigger = host.querySelector<HTMLButtonElement>('[aria-label="选择业务服务"]')!;
  expect(trigger.disabled).toBe(true);
  expect(trigger.parentElement!.querySelector('input')?.value).toBe('生成差旅报销草稿');
  expect(input('出差申请 ID固定值').disabled).toBe(true);
  expect(input('报销单 ID接收变量').disabled).toBe(true);
  expect(latest().model.nodes.at(-1)).toEqual(node);
});

it('脚本切换到未开放业务服务的单据后仍可清除原有服务', async () => {
  const draft = newDraft();
  draft.businessType = leave.key;
  const script = createNode('script', { x: 10, y: 20 });
  script.service = 'createExpense';
  draft.model.nodes.push(script);
  await act(async () => render(draft, script.id, false, [leave]));
  const service = host.querySelector<HTMLButtonElement>('[aria-label="选择业务服务"]')!;
  expect(service.disabled).toBe(false);
  const clear = service.parentElement!.querySelector<HTMLElement>('[aria-label="清空选择"]')!;
  act(() => clear.click());
  expect(service.disabled).toBe(true);
  expect(host.textContent).not.toContain('createExpense');
});

it('无服务的单据不将示例服务显示为本单据可用的业务服务', async () => {
  const draft = newDraft();
  draft.businessType = leave.key;
  const script = createNode('script', { x: 10, y: 20 });
  draft.model.nodes.push(script);
  await act(async () => render(draft, script.id, false, [leave]));
  click('脚本参考');
  click('业务服务', document);
  expect(document.body.textContent).toContain('请假申请未开放业务服务');
  expect(document.body.textContent).not.toContain('当前节点已选择');
  expect(document.body.textContent).toContain('仅返回 true 不会调用业务服务');
});
