import { expect, it } from 'vitest';
import { initialBillValues, buildBillCommand } from '../billRuntime/billValues';
import { listSources, listViewOf, lookupView } from '../billRuntime/listModel';
import { masterTree } from '../billRuntime/masterTree';
import { newDefinition, place } from './model';
import { decodePackage, encodePackage } from './transfer';
import { checkMasterData, matchesMasterStructure } from './masterData';

const catalog = { objectKey: 'demo.office.category', version: 1, properties: [] };
const master = () =>
  newDefinition('demo.office', 'project', '费用承担项目', 't_demo_project', {
    structure: 'GROUPED',
    scope: 'GLOBAL',
    group: catalog,
  });

it('资料重新导入兼容缺省与空分组字段，仍校验已发布的范围和分组来源', () => {
  for (const structure of ['FLAT', 'TREE'] as const) {
    const source = newDefinition('demo.office', 'city', '城市', 't_demo_city', {
      structure,
      scope: 'ORGANIZATION',
    });
    const incoming = decodePackage(encodePackage(source))!.masterData!;
    const published = { ...incoming, groupFieldId: null };
    expect(matchesMasterStructure(published, incoming)).toBe(true);
    expect(matchesMasterStructure(published, { ...incoming, scope: 'GLOBAL' })).toBe(false);
    expect(matchesMasterStructure(published, undefined)).toBe(false);
  }
  const group = master().masterData!;
  expect(matchesMasterStructure(group, { ...group, groupFieldId: 'different' })).toBe(false);
});

it('启停操作允许校验与写入后插件，禁止写入前改值和无效布局列数', () => {
  const definition = master();
  const plugin = {
    id: 'guard',
    key: 'validateProject',
    event: 'enable.validate',
    bindings: {},
    enabled: true,
  };
  definition.plugins = [plugin];
  expect(decodePackage(encodePackage(definition))).toEqual(definition);
  plugin.event = 'disable.afterWrite';
  expect(decodePackage(encodePackage(definition))).toEqual(definition);
  plugin.event = 'disable.beforeWrite';
  expect(decodePackage(encodePackage(definition))).toBeUndefined();
  plugin.event = 'disable.validate';
  definition.layout.children![0]!.maxColumns = 3;
  expect(decodePackage(encodePackage(definition))).toEqual(definition);
  expect(
    decodePackage(encodePackage(definition).replace('"maxColumns": 3', '"maxColumns": 5')),
  ).toBeUndefined();
});

it('分组资料只有主实体，普通字段承载名称和分组，添加分录被拒绝', () => {
  const definition = master();
  const head = definition.entities[0]!;
  expect(head.fields).toMatchObject([
    { key: 'name', type: 'TEXT', column: 'name', required: true },
    { key: 'category', type: 'REFERENCE', target: 'BILL', required: true, objectRef: catalog },
  ]);
  expect(definition.masterData?.groupFieldId).toBe(head.fields[1]!.id);
  expect(definition.operations).toEqual(['save', 'enable', 'disable']);
  expect(checkMasterData(definition)).toBeUndefined();
  expect(
    typeof place(definition, { kind: 'create', tool: 'EntryTable' }, definition.layout.id),
  ).toBe('string');
  expect([...listSources(definition).keys()]).not.toContain('sys:bizDate');
  expect(listViewOf(definition).columns.map((column) => column.path)).toEqual([
    'sys:number',
    head.fields[0]!.id,
    head.fields[1]!.id,
    'sys:enabled',
  ]);
  expect(lookupView(definition).listView?.columns.map((column) => column.path)).toEqual([
    'sys:number',
    head.fields[0]!.id,
  ]);
  expect(initialBillValues(definition, undefined, undefined, '45')).toMatchObject({
    values: { category: { id: '45' } },
  });
});

it('设计包版本与种类一一对应，树形、分组及字段公开契约不能借导入绕过', () => {
  const definition = master();
  expect(decodePackage(encodePackage(definition))).toEqual(definition);
  const decode = (schemaVersion: number) =>
    decodePackage(JSON.stringify({ schemaVersion, definition }));
  expect(decode(2)).toBeUndefined();
  definition.masterData!.lookupFields = [definition.masterData!.groupFieldId!];
  expect(decode(3)).toBeUndefined();
  definition.masterData!.lookupFields = [];
  definition.entities[0]!.fields[1]!.objectRef!.leafOnly = true;
  expect(decode(3)).toBeUndefined();
  const bill = newDefinition('demo.office', 'travel', '申请', 't_demo_travel');
  expect(JSON.parse(encodePackage(bill)).schemaVersion).toBe(2);
  expect(decodePackage(JSON.stringify({ schemaVersion: 3, definition: bill }))).toBeUndefined();
});

it('上级选择排除自身和子孙，停用节点禁止新选，树形保存命令只传上级 ID 和编码', () => {
  const nodes = [
    { id: '10', number: 'A', name: '华南', enabled: true },
    { id: '11', parentId: '10', number: 'B', name: '广东', enabled: true },
    { id: '12', parentId: '11', number: 'C', name: '广州', enabled: true },
    { id: '13', number: 'D', name: '华北', enabled: false },
  ];
  expect(masterTree(nodes, '', '11')).toMatchObject([
    { key: '10', children: [] },
    { key: '13', disabled: true },
  ]);
  expect(masterTree(nodes, '广州')).toMatchObject([
    { children: [{ key: '10', children: [{ key: '11', children: [{ key: '12' }] }] }] },
  ]);
  const definition = newDefinition('demo.office', 'category', '分类', 't_demo_category', {
    structure: 'TREE',
    scope: 'ORGANIZATION',
  });
  const revision = { objectKey: definition.objectKey, publishedVersion: 4, expectedOrgId: '800' };
  const values = initialBillValues(definition, '2026-10-10', undefined, '10');
  expect(
    buildBillCommand(definition, revision, { ...values, number: ' GZ ', values: { name: '广州' } }),
  ).toEqual({ ...revision, number: 'GZ', parentId: '10', values: { name: '广州' }, entries: {} });
});
