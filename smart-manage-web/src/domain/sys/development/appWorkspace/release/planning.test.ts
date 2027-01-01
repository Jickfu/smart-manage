import { expect, it } from 'vitest';
import {
  actionsFor,
  choiceFor,
  choose,
  identity,
  initialSelection,
  mappingIssue,
  resourceOptions,
  retarget,
  syncEntityTables,
} from './planning';
import type { ReleaseResource } from './types';

const source = 'demo.office';
const copy = { mode: 'COPY' as const, application: source, target: 'unit.trip' };
const publish = { mode: 'PUBLISH' as const, application: source, target: source };
const travel: ReleaseResource = {
  kind: 'BILL',
  key: source + '.travel',
  name: '出差申请',
  version: 2,
  changed: true,
  master: false,
  dependencies: [],
  details: [],
  tables: { head: 't_demo_travel', cost: 't_demo_office_travel_cost' },
  entityNames: { head: '单据头', cost: '费用明细' },
};
const expense: ReleaseResource = {
  ...travel,
  key: source + '.expense',
  name: '差旅报销',
  changed: false,
  tables: { head: 't_demo_expense' },
};
const rule: ReleaseResource = {
  ...travel,
  kind: 'RULE',
  key: 'createExpense',
  name: '生成报销',
  changed: false,
  tables: {},
  dependencies: [identity(travel), identity(expense)],
};
const flow: ReleaseResource = {
  ...rule,
  kind: 'FLOW',
  key: 'travel_check',
  name: '差旅审批',
  dependencies: [identity(travel), identity(rule)],
};
const report: ReleaseResource = {
  ...rule,
  kind: 'REPORT',
  key: source + '.expense_report',
  name: '费用统计',
  dependencies: [identity(expense)],
};
const home: ReleaseResource = {
  ...rule,
  kind: 'HOME',
  key: source,
  name: '首页',
  dependencies: [identity(report)],
};
const options = resourceOptions([travel, expense, rule, flow, report, home]);

it('完整复制差旅资源时应用内键、全局流程规则编码和各实体表名均重映射', () => {
  const items = initialSelection(copy, options);
  expect(items.map((item) => item.targetKey)).toEqual([
    'unit.trip.travel',
    'unit.trip.expense',
    'trip_createExpense',
    'trip_travel_check',
    'unit.trip.expense_report',
    'unit.trip',
  ]);
  expect(items[0]?.tables).toEqual({ head: 't_unit_trip_travel', cost: 't_unit_trip_travel_cost' });
  expect(mappingIssue({ ...copy, name: '差旅', items })).toBeUndefined();
  expect(
    mappingIssue({
      ...copy,
      name: '差旅',
      items: items.map((item) =>
        item.key === expense.key ? { ...item, tables: { head: 't_unit_trip_travel' } } : item,
      ),
    }),
  ).toContain('重复');
});

it('更换目标后同步更新系统建议，保留用户手填编码、表名、共享或替换的资料', () => {
  const master = { ...travel, master: true, key: source + '.city' };
  const options = resourceOptions([travel, rule, master]);
  const items = [
    {
      ...choiceFor(copy, travel, 'COPY'),
      tables: { head: 't_unit_train', cost: 't_unit_trip_travel_cost' },
    },
    { ...choiceFor(copy, rule, 'COPY'), targetKey: 'customRule' },
    choiceFor(copy, master, 'SHARE'),
  ];
  const next = retarget(copy, 'unit.rail', items, options);
  expect(next[0]?.targetKey).toBe('unit.rail.travel');
  expect(next[0]?.tables).toEqual({ head: 't_unit_train', cost: 't_unit_rail_travel_cost' });
  expect(next[1]?.targetKey).toBe('customRule');
  expect(next[2]).toEqual({ ...items[2], targetKey: master.key, tables: {} });
  const replacement = { ...choiceFor(copy, master, 'REPLACE'), targetKey: 'unit.common.city' };
  expect(retarget(copy, 'unit.rail', [replacement], options)).toEqual([replacement]);
});

it('页面编码、规则编码和目标表名采用后端相同范围及冲突检查', () => {
  const form = { ...copy, name: '差旅' };
  const original = choiceFor(copy, travel, 'COPY');
  const item = choiceFor(copy, report, 'COPY');
  const code = choiceFor(copy, rule, 'COPY');
  expect(
    mappingIssue({ ...form, items: [original, { ...item, targetKey: original.targetKey }] }),
  ).toContain('目标编码重复');
  for (const targetKey of ['unit.trip.Upper', 'unit.trip.home', 'unit.trip.ticket__line']) {
    expect(mappingIssue({ ...form, items: [{ ...item, targetKey }] })).toContain('末段编码');
  }
  expect(mappingIssue({ ...form, items: [{ ...code, targetKey: 'a'.repeat(65) }] })).toContain(
    '最多64位',
  );
  expect(
    mappingIssue({ ...form, items: [{ ...original, tables: { head: 't_unit_' } }] }),
  ).toContain('目标表名');
});

it('共享资料不复制其内部依赖，切回复制补齐且能处理环形引用', () => {
  const city = {
    ...travel,
    master: true,
    key: source + '.city',
    dependencies: [identity(expense)],
  };
  const catalog = resourceOptions([
    { ...travel, dependencies: [identity(city)] },
    city,
    { ...expense, dependencies: [identity(city)] },
  ]);
  expect(
    choose(copy, catalog, [identity(travel)], [choiceFor(copy, city, 'SHARE')]).map(identity),
  ).toEqual([identity(travel), identity(city)]);
  expect(choose(copy, catalog, [identity(travel)]).map(identity)).toEqual([
    identity(travel),
    identity(city),
    identity(expense),
  ]);
});

it('发布变更单据联动重绑已有规则、流程及依赖，保留其他未确认草稿', () => {
  const changedRule = { ...rule, changed: true };
  const focused = initialSelection(
    publish,
    resourceOptions([travel, expense, changedRule, flow]),
    identity(travel),
  );
  expect(focused.map((item) => [item.key, item.action])).toEqual([
    [travel.key, 'PUBLISH'],
    [rule.key, 'REBIND'],
    [flow.key, 'REBIND'],
    [expense.key, 'REBIND'],
  ]);
  expect(actionsFor('PUBLISH', changedRule)).toEqual(['PUBLISH', 'REBIND']);
  expect(actionsFor('PUBLISH', flow)).toEqual(['REBIND']);
  expect(actionsFor('PUBLISH', { ...expense, changed: true, version: 0 })).toEqual(['PUBLISH']);
  expect(
    initialSelection(publish, resourceOptions([travel, expense, changedRule]))[1]?.action,
  ).toBe('PUBLISH');
});

it('变更单据自动建议下游报表和首页，可取消建议但不能移除报表依赖的来源', () => {
  const catalog = resourceOptions([{ ...expense, changed: true }, report, home]);
  const first = initialSelection(publish, catalog);
  expect(first.map(identity)).toEqual([identity(expense), identity(report), identity(home)]);
  expect(choose(publish, catalog, [identity(expense)], first).map(identity)).toEqual([
    identity(expense),
  ]);
  expect(choose(publish, catalog, [identity(report)], first).map(identity)).toEqual([
    identity(report),
    identity(expense),
  ]);
});

it('依赖从重绑改为发布草稿后补入下游报表和首页，用户仍可移除建议', () => {
  const draft = { ...expense, changed: true };
  const catalog = resourceOptions([draft, rule, report, home]);
  const base = choose(publish, catalog, [identity(rule)]);
  expect(base.map((item) => item.action)).toEqual(['REBIND', 'REBIND']);
  const items = choose(
    publish,
    catalog,
    base.map(identity),
    base,
    choiceFor(publish, draft, 'PUBLISH'),
  );
  expect(items.map(identity)).toEqual([rule, draft, report, home].map(identity));
  expect(items.map((item) => item.action)).toEqual(['REBIND', 'PUBLISH', 'REBIND', 'REBIND']);
  expect(choose(publish, catalog, base.map(identity), items).map(identity)).toEqual(
    base.map(identity),
  );
});

it('目录变化时，发布计划同步本地表名，复制计划保留自定义表名并按标识增删实体', () => {
  const tables = { head: 't_demo_trip', route: 't_demo_trip_route' };
  const catalog = resourceOptions([{ ...travel, tables }]);
  const item = {
    ...choiceFor(copy, travel, 'COPY'),
    tables: { head: 't_unit_custom', cost: 't_unit_cost' },
  };
  const synced = syncEntityTables(copy, catalog, [item, choiceFor(copy, travel, 'SHARE')]);
  expect(synced?.map((choice) => choice.tables)).toEqual([
    { head: 't_unit_custom', route: 't_unit_trip_trip_route' },
    {},
  ]);
  expect(syncEntityTables(copy, catalog, synced!)).toBeUndefined();
  expect(
    syncEntityTables(publish, catalog, [choiceFor(publish, travel, 'PUBLISH')])?.[0]?.tables,
  ).toEqual(tables);
});

it('采购和请假样板引用包外代码对象时，不擅自纳入复制范围', () => {
  const buy = {
    ...rule,
    key: 'generateOrder',
    dependencies: ['BILL:demo.procurement.purchase-requisition', identity(expense)],
  };
  const leave = { ...flow, key: 'leave', dependencies: ['BILL:demo.office.leave'] };
  const items = choose(copy, resourceOptions([expense, buy, leave]), [
    identity(buy),
    identity(leave),
  ]);
  expect(items.map(identity)).toEqual([identity(buy), identity(leave), identity(expense)]);
});
