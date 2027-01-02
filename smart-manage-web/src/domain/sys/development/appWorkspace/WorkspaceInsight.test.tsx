// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { appWorkspaceApi } from './api';
import type { InsightScope, WorkspaceExtensions } from './insightTypes';
import type { WorkspaceResource } from './types';
import WorkspaceInsight from './WorkspaceInsight';

const travel: WorkspaceResource = {
  kind: 'BILL',
  application: 'demo.office',
  resourceId: '33',
  number: 'demo.office.travel',
  name: '出差申请',
  status: 'CHANGED',
  publishedVersion: '1',
};
const report: WorkspaceResource = {
  ...travel,
  resourceId: '34',
  number: 'demo.office.expense',
  name: '差旅报销',
};
const plugins: WorkspaceExtensions = {
  extensions: [
    {
      kind: 'BILL',
      key: 'trimText',
      name: '去除文本首尾空格',
      category: '操作服务',
      provider: 'JAVA',
      events: ['save.beforeWrite', 'submit.beforeWrite'],
      parameters: { text: ['TEXT'] },
      preview: true,
    },
    {
      kind: 'BILL',
      key: 'missingList',
      name: '未装配的列表处理器',
      category: '列表界面',
      provider: 'CLIENT',
      events: ['list.beforeQuery'],
      parameters: {},
    },
  ],
  bindings: [
    {
      owner: travel,
      version: '1',
      key: 'trimText',
      id: 'saveTrim',
      event: 'save.beforeWrite',
      position: 1,
      enabled: false,
      fields: { text: 'reason' },
    },
    {
      owner: travel,
      version: '1',
      key: 'trimText',
      id: 'submitTrim',
      event: 'submit.beforeWrite',
      position: 2,
      enabled: true,
      fields: { text: 'reason' },
      activity: { time: '2026-12-30 08:30:10', success: true, micros: 190 },
    },
  ],
};
let host: HTMLDivElement;
let root: Root;
let client: QueryClient;
let scope: InsightScope;
const locate = vi.fn();
const open = vi.fn();

beforeEach(() => {
  installJsdomBrowserStubs();
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  scope = {
    application: travel.application,
    selected: travel,
    active: true,
    scope: ['workspace-test'],
    locate,
    access: {
      kinds: ['BILL'],
      detail: () => true,
      inspect: () => true,
      formulas: { visible: false, save: false, publish: false, simulate: false },
      relations: true,
      navigation: { open },
    },
  };
});
afterEach(async () => {
  await act(async () => root.unmount());
  host.remove();
  client.clear();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  open.mockClear();
  locate.mockClear();
});
async function render(mode: 'versions' | 'plugins') {
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider
          theme={{ zeroRuntime: true, token: { motion: false } }}
          button={{ autoInsertSpace: false }}
        >
          <WorkspaceInsight mode={mode} {...scope} />
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 20));
  });
}
async function click(label: string) {
  const target = Array.from(host.querySelectorAll<HTMLElement>('button,label')).find(
    (element) => element.textContent === label,
  );
  expect(target, label).toBeDefined();
  await act(async () => target?.click());
}

async function search(text: string) {
  const input = host.querySelector<HTMLInputElement>('.sm-list-filter-search input')!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, text);
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
  await act(async () => {
    input.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', keyCode: 13, bubbles: true }),
    );
  });
}

it('版本选择器按可见种类查询并刷新，列表权限不能代替详情权限', async () => {
  scope.selected = undefined;
  scope.access.kinds = ['BILL', 'RULE'];
  scope.access.inspect = () => false;
  const list = vi.spyOn(appWorkspaceApi, 'listPage').mockResolvedValue({
    pageNum: 1,
    pageSize: 20,
    total: 1,
    records: [travel],
  });
  const compare = vi.spyOn(appWorkspaceApi, 'compare');
  await render('versions');
  const toolbar = host.querySelector('.sm-list-toolbar');
  expect(toolbar?.textContent).toMatch(/业务对象.*单据转换.*刷新/);
  expect(host.textContent).toContain(travel.name);
  expect(
    Array.from(host.querySelectorAll('button')).some((item) => item.textContent === travel.number),
  ).toBe(false);
  await search(' 出差 ');
  expect(list).toHaveBeenLastCalledWith({
    application: travel.application,
    kind: 'BILL',
    keyword: '出差',
    pageNum: 1,
    pageSize: 20,
  });
  await click('单据转换');
  expect(list).toHaveBeenLastCalledWith(
    expect.objectContaining({ kind: 'RULE', keyword: '出差', pageNum: 1 }),
  );
  const count = list.mock.calls.length;
  await click('刷新');
  expect(list).toHaveBeenCalledTimes(count + 1);
  expect(compare).not.toHaveBeenCalled();
});

it('扩展清单和绑定视图复用快速搜索，切换草稿时保留诊断视图', async () => {
  const extensions = vi.spyOn(appWorkspaceApi, 'extensions').mockResolvedValue(plugins);
  await render('plugins');
  expect(host.querySelector('.sm-list-toolbar')?.textContent).toMatch(
    /最新发布.*已保存草稿.*资源清单.*绑定与诊断.*刷新/,
  );
  await search('TRIM');
  expect(host.textContent).not.toContain('missingList');
  await click('trimText');
  expect(host.querySelector('.sm-list-filter-summary')?.textContent).toContain('去除文本首尾空格');
  expect(host.querySelector<HTMLInputElement>('.sm-list-filter-search input')?.value).toBe('');
  await search('submitTrim');
  expect(host.textContent).toContain('submitTrim');
  expect(host.textContent).not.toContain('saveTrim');
  expect(extensions).toHaveBeenCalledTimes(1);
  await click('已保存草稿');
  expect(extensions).toHaveBeenLastCalledWith(travel.application, true, expect.any(AbortSignal));
  expect(host.querySelector<HTMLInputElement>('.sm-list-filter-search input')?.value).toBe(
    'submitTrim',
  );
  await click('刷新');
  expect(extensions).toHaveBeenCalledTimes(3);
  await click('资源清单');
  expect(host.querySelector<HTMLInputElement>('.sm-list-filter-search input')?.value).toBe('');
  expect(host.textContent).toContain('missingList');
  expect(host.querySelector('.sm-list-filter-summary')?.textContent).not.toContain(
    '去除文本首尾空格',
  );
});

it('按实际显示的登记状态和前端诊断文案搜索绑定', async () => {
  const missing = {
    ...plugins.bindings[0]!,
    key: 'missingList',
    id: 'queryHook',
    position: 3,
    event: 'list.beforeQuery',
  };
  vi.spyOn(appWorkspaceApi, 'extensions').mockResolvedValue({
    ...plugins,
    bindings: [...plugins.bindings, missing],
  });
  await render('plugins');
  await click('绑定与诊断');
  await search('已登记');
  expect(host.textContent).toContain('saveTrim');
  expect(host.textContent).not.toContain('queryHook');
  await search('当前前端缺少实现');
  expect(host.textContent).toContain('queryHook');
  expect(host.textContent).not.toContain('saveTrim');
});

it('扩展请求失败后保留视图选择，重试后搜索仍覆盖分页外的绑定', async () => {
  const bindings = Array.from({ length: 21 }, (_, index) => ({
    ...plugins.bindings[0]!,
    id: 'fieldTrim' + (index + 1),
    position: index + 1,
  }));
  const extensions = vi
    .spyOn(appWorkspaceApi, 'extensions')
    .mockRejectedValueOnce(new Error('加载失败'))
    .mockResolvedValue({ ...plugins, bindings });
  await render('plugins');
  await click('绑定与诊断');
  await click('重试');
  await render('plugins');
  expect(host.querySelector('.sm-list-table-meta')?.textContent).toContain('共 21 条');
  expect(host.textContent).not.toContain('fieldTrim21');
  await search('fieldTrim21');
  expect(host.querySelector('.sm-list-table-body')?.textContent).toContain('fieldTrim21');
  expect(host.querySelector('.sm-list-table-meta')?.textContent).toContain('共 1 条');
  expect(extensions).toHaveBeenCalledTimes(2);
});

it('按稳定绑定分别显示状态和本服务回调，定位到宿主设计器中的绑定', async () => {
  vi.spyOn(appWorkspaceApi, 'extensions').mockResolvedValue(plugins);
  await render('plugins');
  expect(host.textContent).toContain('当前前端缺少实现');
  await click('trimText');
  expect(host.textContent).toContain('saveTrim');
  expect(host.textContent).toContain('submitTrim');
  expect(host.textContent).toContain('已停用');
  expect(host.textContent).toContain('190 μs');
  await click(travel.number);
  expect(open).toHaveBeenCalledWith(travel, undefined, 'saveTrim');
});
it('比较结果可从声明冲突定位受影响对象', async () => {
  const compare = vi.spyOn(appWorkspaceApi, 'compare').mockResolvedValue({
    versions: ['DRAFT', '1'],
    baseline: '1',
    candidate: 'DRAFT',
    plugins,
    changes: [
      { type: '新增', section: '布局', path: 'layout/name', after: '新布局' },
      {
        type: '删除',
        section: '基础资料',
        path: 'masterData/lookupFields/[projectLimit]',
        before: '费用上限',
      },
    ],
    relations: [
      ...Array.from({ length: 21 }, (_, index) => ({
        reverse: true,
        path: [travel.number, report.number],
        location: 'field:hint' + index,
        severity: '提示' as const,
        reason: '引用未变化',
      })),
      {
        reverse: false,
        path: [travel.number, 'project'],
        location: 'field:project',
        severity: '阻断',
        reason: '引用目标不可用',
      },
      {
        reverse: true,
        path: [travel.number, report.number],
        resource: report,
        version: '1',
        requiredVersion: '1',
        location: 'field:projectLimit',
        severity: '阻断',
        reason: '公开属性缺失',
      },
    ],
  });
  await render('versions');
  const actions = host.querySelector('.sm-ws-comparison-actions')!;
  expect(
    Array.from(actions.querySelectorAll('button')).map(
      (button) => button.textContent || button.getAttribute('aria-label'),
    ),
  ).toEqual(['选择资源', '打开当前设计', '刷新']);
  expect(actions.querySelector('button[aria-label="刷新"]')?.textContent).toBe('');
  await click('打开当前设计');
  expect(open).toHaveBeenCalledWith(travel);
  expect(compare).toHaveBeenCalledWith(
    { application: travel.application, kind: 'BILL', resourceId: '33' },
    {},
    expect.any(AbortSignal),
  );
  expect(host.textContent).toContain('费用上限');
  const section = Array.from(host.querySelectorAll<HTMLElement>('.sm-list-tree-content span')).find(
    (node) => !node.children.length && node.textContent === '基础资料 (1)',
  );
  expect(section).toBeDefined();
  await act(async () => section!.click());
  expect(host.textContent).not.toContain('新布局');
  expect(host.textContent).toContain('费用上限');
  await click('反向影响 (22)');
  expect(host.textContent).not.toContain('公开属性缺失');
  await click('2 项声明冲突');
  expect(host.textContent).toContain('公开属性缺失');
  expect(host.textContent).toContain('引用目标不可用');
  expect(host.textContent).not.toContain('引用未变化');
  expect(host.querySelector('.sm-list-table-meta')?.textContent).toContain('共 2 条');
  await click(report.number);
  expect(locate).toHaveBeenCalledWith(report);
  await click('扩展绑定 (2)');
  expect(host.querySelector('.sm-list-table-meta')?.textContent).toContain('共 2 条');
  expect(host.querySelector('.sm-list-table-body')?.textContent).toContain('submitTrim');
  await click(travel.number);
  expect(open).toHaveBeenLastCalledWith(travel, undefined, 'saveTrim');
});
it('比较历史目标可查看发布来源和现场差异，不显示当前草稿的发布命令', async () => {
  scope.publish = vi.fn();
  vi.spyOn(appWorkspaceApi, 'compare').mockResolvedValue({
    versions: ['DRAFT', '2', '1'],
    baseline: '2',
    candidate: '1',
    changes: [],
    relations: [],
    plugins,
    history: {
      version: 7,
      publishedVersion: 2,
      restoredFrom: [],
      releases: [
        {
          name: travel.name,
          publishedAt: '2026-08-19 12:23:59',
          publisher: '发布人甲',
          source: '方案安装',
          publishedVersion: 2,
          restoredFrom: [],
        },
      ],
    },
    physical: [
      {
        kind: 'COLUMN',
        name: '目的地',
        key: 'destination',
        tableName: 'public.t_demo_travel',
        column: 'destination',
        published: 'varchar(150)',
        actual: 'varchar(120)',
        candidate: 'varchar(100)',
        drift: true,
      },
    ],
  });
  await render('versions');
  expect(host.textContent).not.toContain('协同发布');
  await click('版本历史');
  expect(host.textContent).toContain('发布人甲');
  expect(host.textContent).toContain('方案安装');
  await click('物理结构');
  expect(host.textContent).toContain('现场结构存在 1 处差异');
  for (const description of ['varchar(150)', 'varchar(120)', 'varchar(100)'])
    expect(host.textContent).toContain(description);
});
it('流程比较刷新后只允许从最新正式版发起协同发布', async () => {
  scope.publish = vi.fn();
  scope.selected = { ...travel, kind: 'FLOW', number: 'travelApproval' };
  scope.access.kinds = ['FLOW'];
  const current = {
    versions: ['DRAFT', '1'],
    baseline: '1',
    candidate: '1',
    changes: [],
    relations: [],
    plugins,
  };
  const compare = vi.spyOn(appWorkspaceApi, 'compare').mockResolvedValue(current);
  await render('versions');
  expect(host.textContent).toContain('协同发布');
  compare.mockResolvedValue({ ...current, versions: ['DRAFT', '2', '1'] });
  await act(async () =>
    host.querySelector<HTMLButtonElement>('button[aria-label="刷新"]')!.click(),
  );
  await vi.waitFor(async () => {
    await act(async () => new Promise((resolve) => setTimeout(resolve, 0)));
    expect(host.textContent).not.toContain('协同发布');
  });
});
it('没有关联授权时不请求受限数据', async () => {
  scope.access.relations = false;
  const api = vi.spyOn(appWorkspaceApi, 'extensions');
  await render('plugins');
  expect(api).not.toHaveBeenCalled();
  expect(host.textContent).toBe('');
});
