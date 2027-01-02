// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { externalReferences, memberScope, removedPublishedMember } from './memberScope';
import { applicationResources, memberSelection, selectedResources } from './members';
import { PublishModal } from './ReleaseHistory';
import type { Catalog, Detail } from './types';

const application = 'demo.repair';
const equipment = {
  key: application + '.equipment',
  name: '设备档案',
  objectKind: 'MASTER_DATA' as const,
  version: 1,
  changed: false,
};
const request = {
  key: application + '.request',
  name: '报修单',
  version: 3,
  changed: true,
  references: [equipment.key],
};
const order = {
  key: application + '.work_order',
  name: '维修工单',
  version: 2,
  changed: false,
  references: [equipment.key],
};
const rule = {
  key: 'repair',
  name: '生成工单',
  source: request.key,
  target: order.key,
  version: 4,
  changed: false,
};
const flow = {
  key: 'repair',
  name: '报修审批',
  source: request.key,
  rules: [rule.key],
  version: 5,
};
const report = {
  key: application + '.cost',
  name: '维修费用',
  source: order.key,
  version: 1,
  changed: false,
};
const catalog: Catalog = {
  bills: [request, order, equipment],
  rules: [rule],
  flows: [flow],
  reports: [report],
};
const options = applicationResources(catalog, application);
const selection = memberSelection(
  options.filter((item) => item.kind === 'REPORT' || item.kind === 'FLOW'),
  options,
);
const scope = memberScope(selectedResources(options, selection), options);

it('同码资源只保护已随方案发布的成员，允许换绑流程发布版本', () => {
  const baseline = { 'FLOW:repair': 5, 'HOME:demo.repair': 1 };
  const changed = applicationResources(
    { ...catalog, flows: [{ ...flow, version: 6, rules: [] }], rules: [] },
    application,
  );
  expect(removedPublishedMember(scope.rows, changed, baseline)).toBeUndefined();
  expect(
    removedPublishedMember(
      scope.rows,
      options.filter((item) => item.kind !== 'FLOW'),
      baseline,
    )?.kind,
  ).toBe('FLOW');
});

it('按当前引用关系展示选入依据，共用资料既可留在包外也可加入同一个包', () => {
  expect(scope.rows.find((item) => item.kind === 'FLOW')?.reason).toBe('直接选择');
  expect(scope.rows.find((item) => item.kind === 'RULE')?.reason).toContain(flow.name);
  const target = scope.rows.find((item) => item.key === order.key)!;
  expect(target.reason).toContain(report.name);
  expect(target.reason).toContain(rule.name);
  expect(target.dependencies).toBe('设备档案（包外）');
  expect(externalReferences(scope)).toMatchObject([
    { key: equipment.key, usedBy: expect.stringContaining(order.name) },
  ]);
  const full = memberScope(options, options);
  expect(externalReferences(full)).toHaveLength(0);
  expect(full.rows.find((item) => item.key === equipment.key)?.reason).toContain(request.name);
});

it('同名流程和同码规则分别列出，重复使用同一规则的流程只出现一次', () => {
  const rows = applicationResources(
    {
      ...catalog,
      rules: [{ ...rule, name: flow.name }],
      flows: [
        { ...flow, rules: [rule.key, rule.key] },
        { ...flow, key: 'urgent' },
      ],
    },
    application,
  );
  const selected = memberScope(rows, rows);
  expect(selected.rows.find((item) => item.kind === 'RULE')?.reason).toBe(
    '依赖带入 · 报修审批（流程 · repair）、报修审批（流程 · urgent）',
  );
  expect(selected.rows.find((item) => item.key === request.key)?.reason).toContain(
    '报修审批（转换规则 · repair）、报修审批（流程 · repair）',
  );
  expect(selected.rows.find((item) => item.key === order.key)?.reason).toBe(
    '依赖带入 · 报修审批、维修费用',
  );
});

it('同名包外引用方按单据编码和菜单编码区分，重复引用按身份去重', () => {
  const rows = applicationResources(
    {
      ...catalog,
      bills: [
        { ...request, references: [equipment.key, equipment.key] },
        { ...order, name: request.name },
      ],
    },
    application,
  );
  const selected = memberScope(rows, options);
  const references = externalReferences(selected, {
    owned: false,
    menus: ['query', 'lookup'].map((number) => ({
      name: '设备查询',
      number,
      objectKey: equipment.key,
      permission: 'read',
      enabled: true,
    })),
  });
  expect(references[0]?.usedBy).toBe(
    '报修单（单据 · demo.repair.request）、报修单（单据 · demo.repair.work_order）、菜单「设备查询」（query）、菜单「设备查询」（lookup）',
  );
});

it('同一包外依赖的菜单和对象条件合并展示，取消目录不残留菜单要求', () => {
  const combined = externalReferences(scope, {
    owned: false,
    menus: [
      {
        name: '设备查询',
        number: 'machine',
        objectKey: equipment.key,
        permission: 'read',
        enabled: true,
      },
    ],
  });
  expect(combined).toHaveLength(1);
  expect(combined[0]?.usedBy).toContain('设备查询');
  expect(combined[0]?.usedBy).toContain(request.name);
  expect(combined[0]?.preparation).toContain('入口权限');
  expect(combined[0]?.preparation).toContain('加入本方案');
  expect(externalReferences(scope)[0]?.usedBy).not.toContain('设备查询');
});

it('发布前区分同码流程和规则的上次交付版本，核对草稿、目录首页及包外引用', async () => {
  const detail: Detail = {
    id: '1',
    version: 7,
    application,
    number: 'repair',
    name: '维修方案',
    updateTime: '2026-01-05 12:00:00',
    latest: '1.0.0',
    releases: [],
    ...selection,
    previousVersions: { 'FLOW:repair': 5, 'RULE:repair': 3, 'HOME:demo.repair': 1 },
    directory: {
      owned: true,
      name: '设备维修',
      menus: [],
      digest: 'snapshot',
      homeVersion: 2,
      homeReports: [report.key],
    },
  };
  installJsdomBrowserStubs();
  const root = createRoot(document.createElement('div'));
  try {
    await act(async () =>
      root.render(
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          <PublishModal
            detail={detail}
            scope={scope}
            busy={false}
            onPublish={vi.fn()}
            onClose={vi.fn()}
          />
        </ConfigProvider>,
      ),
    );
    const cells = (key: string) =>
      [...document.querySelectorAll('tr[data-row-key="' + key + '"] td')].map(
        (cell) => cell.textContent,
      );
    expect(cells('FLOW:repair').join(' ')).toContain('V5 V5 沿用');
    expect(cells('FLOW:repair').join(' ')).toMatch(/受影响，复核依赖 .*RULE:repair/);
    expect(cells('RULE:repair').join(' ')).toContain('V3 V4 换版');
    expect(cells('BILL:' + request.key).join(' ')).toContain('草稿不交付');
    expect(cells('HOME:demo.repair').join(' ')).toContain('V1 V2 换版');
    expect(cells('HOME:demo.repair').join(' ')).toContain(report.key);
    const external = [...document.querySelectorAll<HTMLElement>('[role="tab"]')].find(
      (tab) => tab.textContent === '包外依赖（1）',
    );
    await act(async () => external!.click());
    expect(cells(equipment.key)).toEqual([
      equipment.name,
      equipment.key,
      expect.stringContaining(order.name),
      expect.stringContaining('加入本方案'),
    ]);
  } finally {
    await act(async () => root.unmount());
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  }
});
