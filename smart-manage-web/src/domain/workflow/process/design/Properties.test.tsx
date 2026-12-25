// @vitest-environment jsdom
import { act, useState } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { OperationConfirmProvider } from '@/domain/common/component/OperationConfirmProvider';
import { Properties } from './Properties';
import { createNode, newDraft } from './model';
import type { Business, Draft } from './types';
import { leave, travel } from './__fixtures__/business';

vi.mock('@/api/request', () => ({ default: { post: vi.fn() } }));
vi.mock('@/stores/user', () => ({
  selectIsAdministrator: () => true,
  useUserStore: () => true,
}));
vi.mock('@/domain/sys/monitor/script/ScriptEditor', () => ({ default: () => null }));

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
            onChange={setDraft}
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
  click('展开表格');
  expect(input('变量编码', document).value).toBe('reviewers');
  fill(input('变量名称', document), '会审人员');
  fill(input('变量默认值', document), '101,102');
  click('关闭', document);
  expect(input('变量名称').value).toBe('会审人员');
  expect(input('变量默认值').value).toBe('101,102');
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
  click('节点控制');
  expect(host.textContent).toContain('首人决定');
  click('优先级 1 · 审批通过 → 结束');
  expect(input('条件规则').value).toBe('审批通过');
  fill(input('显示文字'), '三日以上');
  expect(input('条件规则').value).toBe('三日以上');
});
it('脚本参考按当前单据和草稿列出所有读取路径，并说明如何请求已授权动作', async () => {
  const business: Business = {
    ...travel,
    requiredAction: 'createExpense',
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
  script.action = business.requiredAction;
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
  click('Service 调用', dialog);
  expect(dialog.textContent).toContain('当前节点已选择');
  expect(dialog.textContent).toContain('createExpense');
  expect(dialog.textContent).toContain('return true;');
  expect(dialog.textContent).toContain('不调用业务服务');
  expect(dialog.textContent).toContain('WorkflowBusiness.executeAction');
  click('脚本示例', dialog);
  expect(dialog.textContent).toContain('return variables["entries"].length;');
  expect(dialog.textContent).toContain('const amount = variables["estimatedAmount"]');
});

it('脚本切换到未开放业务动作的单据后仍可清除原有动作', async () => {
  const draft = newDraft();
  draft.businessType = leave.key;
  const script = createNode('script', { x: 10, y: 20 });
  script.action = 'createExpense';
  draft.model.nodes.push(script);
  await act(async () => render(draft, script.id, false, [leave]));
  const action = input('业务动作');
  expect(action.disabled).toBe(false);
  const clear = action.closest('.ant-select')!.querySelector<HTMLElement>('.ant-select-clear')!;
  act(() => clear.click());
  expect(action.disabled).toBe(true);
  expect(host.textContent).not.toContain('createExpense');
});

it('无动作的单据不将示例动作显示为本单据可用的 Service', async () => {
  const draft = newDraft();
  draft.businessType = leave.key;
  const script = createNode('script', { x: 10, y: 20 });
  draft.model.nodes.push(script);
  await act(async () => render(draft, script.id, false, [leave]));
  click('脚本参考');
  click('Service 调用', document);
  expect(document.body.textContent).toContain('请假申请未开放业务动作');
  expect(document.body.textContent).not.toContain('当前节点已选择');
  expect(document.body.textContent).toContain('仅返回 true 不会调用 Service');
});
