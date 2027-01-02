import { expect, it } from 'vitest';
import type { ReportCatalog, ReportDefinition } from '../../report/types';
import { bindSource, bindValue, homeIssue, reportIssue } from './designModel';

const source = {
  objectKey: 'demo.office.expense',
  name: '报销',
  version: 2,
  workflow: true,
  fields: [{ id: 'amount', name: '金额', type: 'DECIMAL' as const, scale: 2 }],
};
const catalog: ReportCatalog = {
  sources: [source],
  reports: [{ reportKey: 'demo.office.counts', name: '单据统计', version: 1, hasValue: false }],
};
const report: ReportDefinition = {
  name: '报销金额',
  reportKey: 'demo.office.total',
  objectKey: source.objectKey,
  sourceVersion: 1,
  grouping: 'STATUS',
  period: 'MONTH',
  statuses: ['C'],
  fieldId: 'amount',
  fieldType: 'DECIMAL',
  scale: 4,
  unit: '元',
};

it('换版需显式绑定，失效字段精度和状态不得静默沿用，换单时清除指标和状态', () => {
  expect(reportIssue(report, catalog)).toContain('换版');
  const revised = bindSource(report, source);
  expect(reportIssue(revised, catalog)).toContain('精度');
  expect(reportIssue(revised, { ...catalog, sources: [{ ...source, workflow: false }] })).toContain(
    '已审核',
  );
  const fixed = bindValue(revised, source.fields[0]);
  expect(reportIssue(fixed, catalog)).toBeUndefined();
  expect(reportIssue({ ...fixed, reportKey: 'demo.office.home' }, catalog)).toContain('保留名称');
  expect(bindSource(report, { ...source, objectKey: 'demo.office.travel' })).toMatchObject({
    statuses: [],
    fieldId: undefined,
    scale: undefined,
    fieldType: undefined,
    unit: undefined,
  });
});

it('计划明细可使用父行单位，不能把父行原价设为逐计划累计指标', () => {
  const catalog: ReportCatalog = {
    sources: [
      {
        ...source,
        entries: [
          {
            id: 'materials',
            name: '物料',
            fields: [{ id: 'unit', name: '单位', type: 'TEXT', scale: 0 }, ...source.fields],
          },
          {
            id: 'plans',
            name: '计划',
            parentEntryId: 'materials',
            fields: [{ id: 'quantity', name: '计划量', type: 'DECIMAL', scale: 4 }],
          },
        ],
      },
    ],
    reports: [],
  };
  const lines = {
    mode: 'DETAIL' as const,
    entryId: 'plans',
    columns: ['unit', 'amount', 'quantity'],
    unitFieldId: 'unit',
    drill: true,
    descending: false,
  };
  const detail = { ...report, sourceVersion: 2, lines, fieldId: 'quantity' };
  expect(reportIssue(detail, catalog)).toBeUndefined();
  expect(reportIssue({ ...detail, fieldId: 'amount', scale: 2 }, catalog)).toContain('合计字段');
});

it('首页可清空，计数报表不可充当合计，失效报表不得保存', () => {
  const card = {
    title: '数量',
    reportKey: 'demo.office.counts',
    kind: 'COUNT' as const,
    span: 2 as const,
  };
  expect(homeIssue({ cards: [] }, catalog)).toBeUndefined();
  expect(homeIssue({ cards: [card] }, catalog)).toBeUndefined();
  expect(homeIssue({ cards: [{ ...card, kind: 'TOTAL' }] }, catalog)).toContain('没有合计');
  expect(homeIssue({ cards: [{ ...card, reportKey: 'demo.office.old' }] }, catalog)).toContain(
    '已发布',
  );
  expect(homeIssue({ cards: Array(17).fill(card) }, catalog)).toContain('16');
});
