// @vitest-environment jsdom
import { act, useState } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { App, ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import * as refSelector from '@/domain/common/component/RefSelector';
import { orgQueryKeys } from '@/domain/sys/base/org/queryKeys';
import { ReviewContext } from '@/domain/sys/development/appSolution/review/reviewContext';
import type { Review, Settings } from '@/domain/sys/development/appSolution/review/types';
import SolutionReview from './SolutionReview';

const business = 'demo.office.travel';
const model = {
  schemaVersion: 2,
  nodes: [{ id: 'start', name: '开始', type: 'start', x: 0, y: 0 }],
  edges: [],
};
const review: Review = {
  plan: {
    number: 'trip',
    name: '差旅',
    lineage: 'lineage',
    digest: 'digest',
    application: 'demo.office',
    readOnly: true,
    issues: [],
    impacts: [],
    definitions: [],
    items: [],
    planId: '',
    release: '1.0.0',
  },
  settings: { mappings: [], routes: [], samples: [], authorizations: [] },
  flows: [
    {
      code: 'trip-review',
      business,
      restricted: true,
      model: JSON.stringify(model),
      previous: [
        {
          code: 'old',
          version: 6,
          bindings: ['总部出差'],
          model: JSON.stringify({ ...model, nodes: [{ ...model.nodes[0], name: '原起点' }] }),
        },
        {
          code: 'old',
          version: 5,
          bindings: ['分部出差', '常规出差'],
          model: JSON.stringify({ ...model, nodes: [{ ...model.nodes[0], x: 100 }] }),
        },
      ],
      fields: { amount: 'NUMBER', travelType: 'TEXT' },
      conditionLabels: { amount: '预计金额', travelType: '出差类型' },
      collections: { costs: { amount: 'NUMBER', prepaid: 'TEXT' } },
      detailLabels: { costs: '预计费用', 'costs.amount': '金额', 'costs.prepaid': '已预付' },
      fieldHints: {
        travelType: { kind: 'ENUM', options: [{ value: 'LOCAL', label: '市内', disabled: false }] },
        'costs.prepaid': {
          kind: 'BOOLEAN',
          options: [
            { value: 'true', label: '是', disabled: false },
            { value: 'false', label: '否', disabled: false },
          ],
        },
      },
      details: ['生成差旅报销草稿'],
    },
  ],
  references: [],
  bindings: [
    {
      route: {
        name: '总部出差',
        flow: 'old',
        scope: 'ORG',
        orgId: '20',
        includeChildren: true,
        priority: 30,
        bindingId: '9007199254740997',
        bindingVersion: 9,
        condition:
          '{"logic":"AND","rules":[{"field":"amount","operator":"GE","value":"100"},{"field":"travelType","operator":"EQ","value":"LOCAL"}]}',
      },
      business,
      enabled: true,
      publishedVersion: 6,
    },
  ],
  orgNames: { '20': '总部' },
  applicantNames: {},
  details: [],
  seats: [],
  trials: [],
  issues: [],
  reviewId: '',
  approved: false,
};
let root: Root;
let host: HTMLDivElement;
let client: QueryClient;
const change = vi.fn();
beforeEach(() => {
  installJsdomBrowserStubs();
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  client.setQueryData(orgQueryKeys.tree(false), []);
});
afterEach(() => {
  act(() => root.unmount());
  host.remove();
  client.clear();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  change.mockClear();
});
function Harness({ tab, stale }: { tab: string; stale: boolean }) {
  const [settings, setSettings] = useState<Settings>(review.settings);
  return (
    <ReviewContext.Provider
      value={{
        review,
        settings,
        disabled: false,
        flowStale: stale,
        change: (patch) => {
          change(patch);
          setSettings({ ...settings, ...patch });
        },
      }}
    >
      <SolutionReview active resourceId={tab} />
    </ReviewContext.Provider>
  );
}
function open(tab: string, stale = false) {
  act(() =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          <App>
            <Harness tab={tab} stale={stale} />
          </App>
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
}
function button(label: string) {
  return Array.from(host.querySelectorAll('button')).find(
    (item) => item.textContent?.replaceAll(' ', '') === label,
  )!;
}
function click(label: string) {
  act(() => button(label).click());
}
it('沿用现场组织、优先级、条件和修订号，指定组织切全部时显式清除组织与下级标记', () => {
  open('routes');
  click('沿用并切换');
  const switched = { ...review.bindings[0]!.route, flow: 'trip-review' };
  expect(change).toHaveBeenCalledWith({ routes: [switched] });
  expect(host.querySelector<HTMLInputElement>('input[aria-label="启动条件"]')?.value).toContain(
    '预计金额',
  );
  expect(host.querySelector<HTMLInputElement>('input[aria-label="启动条件"]')?.value).toContain(
    '市内',
  );
  act(() => host.querySelector<HTMLInputElement>('input[type="radio"][value="ALL"]')!.click());
  expect(change).toHaveBeenLastCalledWith({
    routes: [{ ...switched, scope: 'ALL', orgId: null, includeChildren: false }],
  });
  click('新增适用方案');
  expect(change.mock.calls.at(-1)?.[0].routes[1]).toMatchObject({
    scope: 'ORG',
    includeChildren: false,
  });
});
it('试算沿用候选字段及明细，不可将明细 JSON 当作普通变量', () => {
  open('samples');
  click('新增样例');
  expect(host.textContent).toContain('预计金额');
  expect(host.textContent).toContain('预计费用');
  expect(change).toHaveBeenCalledWith({ samples: [{ business, variables: { costs: '[]' } }] });
  click('新增明细行');
  expect(change).toHaveBeenLastCalledWith({
    samples: [{ business, variables: { costs: '[{}]' } }],
  });
});
it('候选业务的试算明细保留布尔编码 false，沿用明细字符串格式', async () => {
  open('samples');
  click('新增样例');
  click('新增明细行');
  const select = host.querySelector<HTMLInputElement>('input[aria-label="预计费用第1行已预付"]')!;
  await act(async () => {
    select.dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
  });
  await act(async () => document.querySelector<HTMLElement>('[title="否"]')!.click());
  expect(change).toHaveBeenLastCalledWith({
    samples: [{ business, variables: { costs: '[{"prepaid":"false"}]' } }],
  });
});
it('样例中的组织和申请人 ID 相同时分别回显名称', () => {
  vi.spyOn(refSelector, 'default').mockImplementation(({ modalTitle, value, onChange }) => (
    <button
      type="button"
      onClick={() =>
        onChange?.({ id: '1', name: modalTitle === '选择试算组织' ? '测试公司' : '管理员' })
      }
    >
      {value && !Array.isArray(value) ? String(value.name) : modalTitle}
    </button>
  ));
  open('samples');
  click('新增样例');
  click('选择试算组织');
  click('选择样例申请人');
  expect(host.textContent).toContain('测试公司');
  expect(host.textContent).toContain('管理员');
});
it('移除样例不会把已选明细带到下一组样例', () => {
  open('samples');
  click('新增样例');
  click('新增明细行');
  click('新增样例');
  click('新增明细行');
  act(() => host.querySelector<HTMLElement>('[role="tab"]')!.click());
  act(() => host.querySelector<HTMLInputElement>('tbody input[type="checkbox"]')!.click());
  expect(button('删除选中行').disabled).toBe(false);
  click('移除当前样例');
  expect(button('删除选中行').disabled).toBe(true);
  expect(change).toHaveBeenLastCalledWith({
    samples: [{ business, variables: { costs: '[{}]' } }],
  });
});
it('映射或适用方案变化后，不能依据旧流程快照授权', () => {
  open('flows', true);
  const authorization = host.querySelector<HTMLInputElement>('input[type="checkbox"]')!;
  expect(authorization.disabled).toBe(true);
  act(() => authorization.click());
  expect(change).not.toHaveBeenCalled();
});
it('显示本地版本变化，受限能力须主动勾选并允许撤回', () => {
  open('flows');
  expect(host.textContent).toContain('修改节点「开始」的名称');
  expect(host.textContent).toContain('old V5 · 分部出差、常规出差');
  expect(host.textContent).toContain('修改节点「开始」的位置');
  const authorization = host.querySelector<HTMLInputElement>('input[type="checkbox"]')!;
  expect(authorization.checked).toBe(false);
  act(() => authorization.click());
  expect(change).toHaveBeenLastCalledWith({ authorizations: ['trip-review'] });
  act(() => authorization.click());
  expect(change).toHaveBeenLastCalledWith({ authorizations: [] });
});
