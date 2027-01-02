import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { expect, it } from 'vitest';
import { carryRows, compileCarry } from '@/domain/sys/development/billDesign/carryModel';
import { checkReferences } from '@/domain/sys/development/billDesign/referenceModel';
import { decodePackage, encodePackage } from '@/domain/sys/development/billDesign/transfer';
import {
  ruleReferenceExamples,
  referenceExamplePage,
  previewSelections,
} from '@/domain/sys/development/billRuntime/billSample';
import { businessPlan } from '@/domain/sys/development/billRuntime/businessRules';
import { selectionContext } from '@/domain/sys/development/billRuntime/referenceSelection';

function loadSample(name: string) {
  const path = resolve(
    process.cwd(),
    '../smart-manage-server/domains/demo/docs',
    name + '.bill.json',
  );
  const definition = decodePackage(readFileSync(path, 'utf8'));
  if (!definition) throw new Error('无法读取样板 ' + name);
  return definition;
}

it('采购资料、订单与入库定义可导入，计划按物料行核对数量，降级格式拒绝丢失关系', () => {
  for (const name of ['supplier', 'material', 'purchase_receipt', 'purchase_order']) {
    const model = loadSample('procurement/' + name);
    expect(decodePackage(encodePackage(model))).toEqual(model);
    expect(checkReferences(model)).toBeUndefined();
    expect(businessPlan(model).error).toBeUndefined();
  }
  const order = loadSample('procurement/purchase_order');
  expect(order.entities[2]).toMatchObject({
    parentEntryId: 'purchaseItems',
    parentQuantityFieldId: 'item_quantity',
    quantityFieldId: 'schedule_quantity',
  });
  expect(JSON.parse(encodePackage(order)).schemaVersion).toBe(11);
  delete order.commands;
  expect(JSON.parse(encodePackage(order)).schemaVersion).toBe(10);
  expect(decodePackage(JSON.stringify({ schemaVersion: 8, definition: order }))).toBeUndefined();
});

it('原差旅组合版映射可直接编辑，跨实体带入复用现有接收字段并检查合计依赖', () => {
  const model = loadSample('office/master-data/travel');
  const project = model.entities[0]!.fields.find((item) => item.key === 'project')!;
  const rows = carryRows(model, project);
  expect(rows).toMatchObject([
    { mode: 'PICK', targetId: 'travelHead_applicationLimit', property: 'field:projectLimit' },
  ]);
  const result = compileCarry(model, project, [
    ...rows,
    {
      mode: 'EMPTY',
      key: 'row',
      entityId: 'travelCosts',
      targetId: 'travelCosts_notes',
      property: 'name',
    },
  ]);
  if (typeof result === 'string') throw new Error(result);
  expect(checkReferences(result)).toBeUndefined();
  expect(carryRows(model, project)).toHaveLength(1);
  expect(carryRows(result, project)).toHaveLength(2);
  const text = encodePackage(result);
  expect(JSON.parse(text).schemaVersion).toBe(8);
  expect(decodePackage(text)).toEqual(result);
  project.rules = {
    selection: {
      base: {
        match: 'ALL',
        conditions: [
          {
            attribute: 'field:projectLimit',
            operator: 'GE',
            fieldId: 'travelHead_estimatedAmount',
          },
        ],
      },
    },
  };
  expect(businessPlan(model).error).toBeUndefined();
  expect(
    compileCarry(model, project, [
      ...rows,
      {
        mode: 'EMPTY',
        key: 'amount',
        entityId: 'travelCosts',
        targetId: 'travelCosts_amount',
        property: 'field:projectLimit',
      },
    ]),
  ).toContain('循环');
});

it('差旅分录按单头和同行金额逐行过滤，预览在分页前筛选并标明实际分支和错误行', () => {
  const model = loadSample('office/master-data/travel');
  const detail = model.entities[1]!;
  const project = structuredClone(
    model.entities[0]!.fields.find((item) => item.key === 'project')!,
  );
  project.id = 'costProject';
  detail.fields.push(project);
  project.rules = {
    selection: {
      branches: [
        {
          enabled: true,
          name: '校验上限',
          when: {
            match: 'ALL',
            conditions: [{ attribute: 'travelHead_destination', operator: 'NOT_EMPTY' }],
          },
          thenGroup: {
            match: 'ALL',
            conditions: [
              { attribute: 'field:projectLimit', operator: 'GE', fieldId: 'travelCosts_amount' },
            ],
          },
          elseGroup: {
            match: 'ANY',
            conditions: [{ attribute: 'number', operator: 'EQ', value: '001' }],
          },
        },
      ],
    },
  };
  expect(checkReferences(model)).toBeUndefined();
  const examples = ruleReferenceExamples(model);
  const head = { destination: '杭州' };
  const page = (header: Record<string, string>, amount: string) =>
    referenceExamplePage(
      project,
      examples.get(project.id),
      1,
      1,
      '',
      model,
      selectionContext(model, detail, project, header, { amount }, true),
    );
  expect(page({}, '500').records[0]?.number).toBe('001');
  expect(page(head, '500').total).toBe(1);
  expect(page(head, '').total).toBe(0);
  const selected = page(head, '500').records[0]!;
  const report = previewSelections(
    model,
    {
      values: head,
      entries: {
        [detail.key]: [
          { values: { amount: '500', project: selected } },
          { values: { amount: '12000', project: selected } },
        ],
      },
    },
    examples,
  );
  expect(report.issue?.path).toEqual(['entries', detail.key, 1, 'values', 'project']);
  expect(report.trace[0]).toContain('校验上限 · 成立');
  expect(report.trace[1]).toContain('第 2 行');
});

it('差旅列表只同步启用的过滤，用来源项目标识还原费用上限，来源缺失或选择多项时不放开候选', () => {
  const model = loadSample('office/master-data/travel');
  const source = model.entities[0]!.fields.find((item) => item.key === 'project')!;
  const project = { ...source, id: 'detailProject', key: 'detailProject' };
  model.entities[1]!.fields.push(project);
  project.rules = {
    selection: {
      base: {
        match: 'ALL',
        conditions: [
          {
            attribute: 'field:projectLimit',
            operator: 'EQ',
            fieldId: source.id,
            property: 'field:projectLimit',
          },
        ],
      },
    },
  };
  const examples = ruleReferenceExamples(model);
  const page = (value: unknown) =>
    referenceExamplePage(
      project,
      examples.get(project.id),
      1,
      100,
      undefined,
      model,
      { [source.id]: value },
      'LIST',
      examples,
    );
  expect(page(null).total).toBeGreaterThan(1);
  project.rules.selection!.applyToList = true;
  expect(page(null).total).toBe(0);
  expect(page(['preview', 'preview-002']).total).toBe(0);
  const large = examples
    .get(source.id)!
    .find((item) => item.properties?.['field:projectLimit'] === '10000')!;
  expect(page(large.id).records.map((item) => item.properties?.['field:projectLimit'])).toEqual([
    '10000',
  ]);
});

it('设备维修用公开安装位置配置固定过滤和持续取值，停用或存在分支的业务规则不被批量编辑替换', () => {
  const model = loadSample('repair/request');
  const device = model.entities[0]!.fields.find((item) => item.key === 'equipment')!;
  device.rules = {
    selection: {
      applyToList: true,
      base: {
        match: 'ALL',
        conditions: [{ attribute: 'field:site', operator: 'PREFIX', value: '二号楼' }],
      },
    },
  };
  const samples = ruleReferenceExamples(model);
  expect(referenceExamplePage(device, samples.get(device.id), 1, 10, undefined, model).total).toBe(
    1,
  );
  const result = compileCarry(model, device, [
    { key: 'site', entityId: 'header', targetId: 'issue', mode: 'COMPUTE', property: 'field:site' },
  ]);
  if (typeof result === 'string') throw new Error(result);
  const mapping = carryRows(result, device)[0]!;
  expect(mapping.mode).toBe('COMPUTE');
  const rule = result.rules!.find((item) => item.id === mapping.ruleId)!;
  expect(compileCarry(result, device, [mapping])).toEqual(result);
  rule.enabled = false;
  expect(carryRows(result, device)).toHaveLength(0);
  rule.enabled = true;
  rule.conditions = [{ fieldId: 'priority', operator: 'EQ', literal: 'URGENT' }];
  expect(carryRows(result, device)).toHaveLength(0);
});
