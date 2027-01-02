import { describe, it, expect } from 'vitest';
import { newDefinition } from '../billDesign/model';
import { compositionStart } from './useComposition';
import { externalReferences, memberScope } from './memberScope';
import { preflightIssues } from './archive';
import { resourceName } from '../delivery/resources';
import {
  applicationResources,
  masterDependencies,
  memberSelection,
  publicationVersions,
  selectedResources,
  selectionError,
} from './members';
import type { Catalog, Plan } from './types';

const travel = { key: 'demo.office.travel', name: '出差申请', version: 8, changed: true };
const expense = { key: 'demo.office.expense', name: '差旅报销', version: 3, changed: false };
const purchase = { ...expense, key: 'demo.procurement.purchase' };
const rule = {
  key: 'createExpense',
  name: '生成差旅报销草稿',
  version: 4,
  changed: false,
  source: travel.key,
  target: expense.key,
};
const catalog: Catalog = {
  bills: [travel, expense, purchase],
  rules: [rule, { ...rule, key: 'buy', target: purchase.key }],
  reports: [],
  flows: [],
};
const selected = { bills: [travel.key, expense.key], rules: [rule.key], reports: [], flows: [] };
const first = { key: 'createExpense', name: '出差审批', source: travel.key, version: 1, rules: [] };
const second = { ...first, version: 2, rules: [rule.key] };

describe('工作台制作方案', () => {
  it('按应用预选正式版，等待同一流程的版本选择，续发保留原版并标记新流程', () => {
    const options = applicationResources({ ...catalog, flows: [first, second] }, 'demo.office');
    const start = compositionStart({ composeMode: 'application' }, options, []);
    expect(start.members).toEqual(selected);
    expect(start.notice).toContain('多个发布版');
    const existing = memberScope(
      selectedResources(options, { ...selected, flows: [first] }),
      options,
    );
    expect(existing.newer).toEqual([second.name + ' V2']);
    expect(existing.omitted).toContainEqual(
      expect.objectContaining({ key: travel.key, reason: expect.stringContaining('正式版 V8') }),
    );
    expect(existing.rows.find((item) => item.kind === 'FLOW')?.version).toBe(1);
  });
  it('单个资源按类型加编码定位，同码流程不会替代转换规则，单据可保留包外资料', () => {
    const project = { ...expense, key: 'demo.office.project', objectKind: 'MASTER_DATA' as const };
    const options = applicationResources(
      {
        ...catalog,
        bills: [{ ...travel, references: [project.key] }, expense, project],
        flows: [first],
      },
      'demo.office',
    );
    const start = compositionStart(
      {
        composeMode: 'resource',
        composeKind: 'RULE',
        composeKey: rule.key,
        composeName: rule.name,
      },
      options,
      [],
    );
    expect(start.members).toEqual(selected);
    const scope = memberScope(selectedResources(options, start.members!), options);
    expect(externalReferences(scope)).toContainEqual(
      expect.objectContaining({ key: project.key, preparation: expect.stringContaining('V3') }),
    );
    expect(masterDependencies(scope.rows, options).map((item) => item.key)).toEqual([project.key]);
  });
  it('按类型判定归属，其他方案的资源不自动接管，续发仍可保留或换版', () => {
    const managed = ['RULE:' + rule.key];
    const packaged = { ...catalog, flows: [first], managed };
    const options = applicationResources(packaged, 'demo.office');
    const start = compositionStart({ composeMode: 'application' }, options, []);
    expect(start.members?.rules).toEqual([]);
    expect(start.members?.flows).toEqual([{ key: first.key, version: first.version }]);
    expect(selectionError(selectedResources(options, selected))).toContain('其他方案管理');
    const own = applicationResources(packaged, 'demo.office', { ['RULE:' + rule.key]: 3 });
    expect(selectionError(selectedResources(own, selected))).toBeUndefined();
    expect(memberScope(selectedResources(options, start.members!), options).omitted).toContainEqual(
      expect.objectContaining({
        key: rule.key,
        kind: 'RULE',
        reason: expect.stringContaining('其他方案管理'),
      }),
    );
  });
  it('超过100项明确提示，不能截断尾部成员后静默交付', () => {
    const options = applicationResources(
      {
        ...catalog,
        bills: Array.from({ length: 101 }, (_, index) => ({
          ...expense,
          key: expense.key + index,
        })),
      },
      'demo.office',
    );
    const start = compositionStart({ composeMode: 'application' }, options, []);
    expect(start.notice).toContain('101');
    expect(start.members).toBeUndefined();
  });
});

describe('方案成员', () => {
  it('模板带入报表、计量规则和目标单据，代码来源仅保留外部依赖', () => {
    const codeKey = 'demo.office.code-request';
    const totals = {
      ...expense,
      key: 'demo.office.progress',
      name: '执行进度',
      source: codeKey,
      codeKey,
      rules: [rule.key],
    };
    const print = {
      ...expense,
      key: 'demo.office.progress_print',
      name: '进度明细',
      source: totals.key,
      printPurpose: 'REPORT' as const,
    };
    const options = applicationResources(
      {
        ...catalog,
        rules: [{ ...rule, codeKey, source: codeKey }],
        reports: [totals],
        prints: [print],
      },
      'demo.office',
    );
    const members = memberSelection(
      options.filter((item) => item.kind === 'PRINT'),
      options,
    );
    expect(members).toEqual({
      prints: [print.key],
      reports: [totals.key],
      bills: [expense.key],
      rules: [rule.key],
      flows: [],
    });
    const scope = memberScope(selectedResources(options, members), options);
    expect(externalReferences(scope)).toContainEqual(
      expect.objectContaining({
        key: codeKey,
        preparation: expect.stringContaining('批量报表投影和计量读取'),
      }),
    );
    expect(publicationVersions(selectedResources(options, members))).toMatchObject({
      'PRINT:demo.office.progress_print': 3,
    });
  });
  it('报表加入时补齐同应用单据，整包确认使用带类型版本键，首页只随目录交付', () => {
    const report = { ...expense, name: '申请统计', key: 'demo.office.totals', source: travel.key };
    const options = applicationResources(
      { ...catalog, reports: [report, { ...report, key: 'demo.procurement.other' }] },
      'demo.office',
    );
    const reports = options.filter((item) => item.kind === 'REPORT');
    expect(reports).toHaveLength(1);
    expect(selectionError(reports)).toContain('未选全');
    const members = memberSelection(reports, options);
    expect(members.bills).toEqual([travel.key]);
    const rows = selectedResources(options, members);
    expect(selectionError(rows)).toBeUndefined();
    expect(publicationVersions(rows)).toEqual({
      'BILL:demo.office.travel': 8,
      'REPORT:demo.office.totals': 3,
    });
    expect(resourceName({ kind: 'HOME' })).toBe('应用首页');
    expect(selectionError(selectedResources([], members))).toContain('不可用');
  });
  it('资料可单独交付，也可主动补齐同一应用的分组依赖，成员与审批确认沿用稳定身份', () => {
    const category = {
      ...expense,
      key: 'demo.office.category',
      name: '项目分类',
      objectKind: 'MASTER_DATA' as const,
    };
    const project = {
      ...category,
      key: 'demo.office.project',
      name: '费用承担项目',
      references: [category.key],
    };
    const external = { ...category, key: 'demo.base.region' };
    const options = applicationResources(
      {
        bills: [
          category,
          project,
          external,
          { ...travel, references: [project.key, external.key] },
          { ...expense, references: [project.key] },
        ],
        rules: [rule],
        reports: [],
        flows: [second],
      },
      'demo.office',
    );
    const standalone = memberSelection([options[0]!], options);
    expect(standalone).toEqual({ bills: [category.key], rules: [], reports: [], flows: [] });
    expect(selectionError(selectedResources(options, standalone))).toBeUndefined();
    expect(resourceName(options[0]!)).toBe('基础资料');
    const rows = selectedResources(options, {
      ...selected,
      flows: [{ key: second.key, version: 2 }],
    });
    const additions = masterDependencies(rows, options);
    expect(additions.map((item) => item.key)).toEqual([project.key, category.key]);
    expect(masterDependencies([...rows, ...additions], options)).toEqual([]);
    expect(publicationVersions([...rows, ...additions])).toMatchObject({
      'BILL:demo.office.project': 3,
      'BILL:demo.office.category': 3,
    });
    expect(publicationVersions(additions)).toEqual({
      'demo.office.project': 3,
      'demo.office.category': 3,
    });
  });
  it('按选定发布版本补齐同应用内的单据和转换，不同类型可以同码', () => {
    const options = applicationResources(
      { ...catalog, flows: [first, second, { ...first, key: '异应用', source: purchase.key }] },
      'demo.office',
    );
    const flows = options.filter((item) => item.kind === 'FLOW');
    expect(flows.map((item) => item.version)).toEqual([1, 2]);
    expect(memberSelection([flows[0]!], options)).toEqual({
      bills: [travel.key],
      rules: [],
      reports: [],
      flows: [{ key: first.key, version: 1 }],
    });
    const members = memberSelection([flows[1]!], options);
    expect(members).toEqual({ ...selected, flows: [{ key: second.key, version: 2 }] });
    const rows = selectedResources(options, members);
    expect(selectionError(rows)).toBeUndefined();
    expect(publicationVersions(rows)).toEqual({
      'BILL:demo.office.travel': 8,
      'BILL:demo.office.expense': 3,
      'RULE:createExpense': 4,
      'FLOW:createExpense': 2,
    });
    expect(selectionError([...rows, flows[0]!])).toContain('只能选择一个');
    expect(selectionError(rows.filter((row) => row.kind !== 'RULE'))).toContain('未选全');
  });
  it('已选版消失时不改选其他版本，规则缺失时不忽略依赖', () => {
    const options = applicationResources({ ...catalog, flows: [second], rules: [] }, 'demo.office');
    const missing = selectedResources(options, {
      bills: [travel.key],
      rules: [],
      reports: [],
      flows: [{ key: first.key, version: 1 }],
    });
    expect(missing[1]).toMatchObject({ missing: true, key: first.key, version: 1 });
    expect(selectionError(missing)).toContain('不可用');
    const members = memberSelection([options[2]!], options);
    expect(selectionError(selectedResources(options, members))).toContain(
      '转换规则「createExpense」',
    );
  });
  it('只列出同一应用的已发布资源，选择规则自动补齐两端且按稳定键去重', () => {
    const options = applicationResources(catalog, 'demo.office');
    expect(options.map((item) => item.key)).toEqual([travel.key, expense.key, rule.key]);
    expect(memberSelection([options[2]!], options)).toEqual(selected);
    expect(memberSelection([options[0]!, options[2]!], options)).toEqual(selected);
    expect(selectionError(options)).toBeUndefined();
    expect(selectionError([options[0]!, options[2]!])).toContain('未选全');
  });
  it('原成员从目录消失时保留编码以便明确移除，禁止静默覆盖', () => {
    const options = applicationResources(
      { bills: [travel], rules: [rule], reports: [], flows: [] },
      'demo.office',
    );
    const rows = selectedResources(options, selected);
    expect(rows.filter((item) => item.missing).map((item) => item.key)).toEqual([
      expense.key,
      rule.key,
    ]);
    expect(selectionError(rows)).toContain('不可用');
    expect(selectionError([])).toContain('至少');
    expect(selectionError(Array(101).fill(rows[0]))).toContain('100');
  });
});

it('前端缺失启用的列表插件时保留服务端冲突并阻止安装', () => {
  const definition = newDefinition('demo.office', 'travel', '出差申请', 't_demo_travel');
  definition.plugins = [
    { id: 'keyword', event: 'list.beforeQuery', key: 'notInstalled', enabled: true, bindings: {} },
  ];
  const plan: Plan = {
    name: '差旅',
    number: 'trip',
    release: '1.0.0',
    planId: 'id',
    readOnly: false,
    impacts: [],
    lineage: 'lineage',
    application: 'demo.office',
    digest: 'digest',
    items: [],
    issues: ['有本地修改'],
    definitions: [definition],
  };
  const design = {
    apps: [],
    plugins: [
      { key: 'notInstalled', events: ['list.beforeQuery'], name: '筛选插件', parameters: [] },
    ],
  };
  expect(preflightIssues(plan, design)).toEqual([
    '有本地修改',
    '出差申请（demo.office.travel） · 当前前端未部署插件：筛选插件',
  ]);
  definition.plugins[0]!.enabled = false;
  expect(preflightIssues(plan, design)).toEqual(['有本地修改']);
});

it('混合规则只补齐设计单据，包外代码单据不能选入成员或替代另一应用的设计单据', () => {
  const codeKey = 'demo.procurement.purchase-requisition';
  const mixed = applicationResources(
    {
      ...catalog,
      rules: [
        { ...rule, source: codeKey, codeKey },
        { ...rule, key: 'reverse', target: codeKey, codeKey },
        { ...rule, key: 'foreign', source: codeKey, target: purchase.key, codeKey },
      ],
    },
    'demo.office',
  );
  const rules = mixed.filter((item) => item.kind === 'RULE');
  const selection = memberSelection(rules, mixed);
  expect(selection.rules).toEqual([rule.key, 'reverse']);
  expect(selection.bills).toEqual([expense.key, travel.key]);
  expect(selectionError(selectedResources(mixed, selection))).toBeUndefined();
});
