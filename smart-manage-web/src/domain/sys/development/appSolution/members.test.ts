import { describe, it, expect } from 'vitest';
import { newDefinition } from '../billDesign/model';
import { preflightIssues } from './archive';
import {
  applicationResources,
  memberSelection,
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
};
const selected = { bills: [travel.key, expense.key], rules: [rule.key] };

describe('方案成员', () => {
  it('只列出同一应用的已发布资源，选择规则自动补齐两端且按稳定键去重', () => {
    const options = applicationResources(catalog, 'demo.office');
    expect(options.map((item) => item.key)).toEqual([travel.key, expense.key, rule.key]);
    expect(memberSelection([options[2]!])).toEqual(selected);
    expect(memberSelection([options[0]!, options[2]!])).toEqual(selected);
    expect(selectionError(options)).toBeUndefined();
    expect(selectionError([options[0]!, options[2]!])).toContain('未选全');
  });
  it('原成员从目录消失时保留编码以便明确移除，禁止静默覆盖', () => {
    const options = applicationResources({ bills: [travel], rules: [rule] }, 'demo.office');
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
