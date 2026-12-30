import { describe, it, expect } from 'vitest';
import { newDefinition } from '../billDesign/model';
import { preflightIssues } from './archive';
import {
  applicationResources,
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
  flows: [],
};
const selected = { bills: [travel.key, expense.key], rules: [rule.key], flows: [] };
const first = { key: 'createExpense', name: '出差审批', source: travel.key, version: 1, rules: [] };
const second = { ...first, version: 2, rules: [rule.key] };

describe('方案成员', () => {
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
      { bills: [travel], rules: [rule], flows: [] },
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
