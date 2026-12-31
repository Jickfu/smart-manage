import { StandardBillStatus } from '@/domain/common/bill/billStatus';
import { beijingNow, DATE_FORMAT } from '@/domain/common/component/beijingTime';
import { isReference } from './billValues';
import { numberingExample } from './numbering';
import type { BillDefinition, BillEntity, BillField, BillOption, BillRecord } from './types';

function exampleValue(
  field: Pick<BillField, 'name' | 'options' | 'maxLength'> & { type: string },
  today: string,
) {
  const option = field.options?.find((item) => !item.disabled)?.value;
  switch (field.type) {
    case 'BOOLEAN':
      return true;
    case 'DATE':
      return today;
    case 'DATETIME':
      return today + ' 09:30:00';
    case 'DECIMAL':
      return '0';
    case 'INTEGER':
      return '1';
    case 'TEXT':
      return ('示例' + field.name).slice(0, field.maxLength ?? 255);
    case 'ENUM':
      return option ?? null;
    case 'MULTI_ENUM':
      return option ? [option] : [];
    case 'MULTI_REFERENCE':
      return ['preview'];
    default:
      return 'preview';
  }
}

export function sampleReference(
  field: BillField,
  today: string = beijingNow().format(DATE_FORMAT),
) {
  const properties = Object.fromEntries(
    (field.objectRef?.properties ?? []).map((property) => {
      if (property.id === 'billStatus') return [property.id, StandardBillStatus.SAVED];
      const value =
        property.type === 'ENUM' ? '示例' + property.name : exampleValue(property, today);
      return [property.id, String(value ?? '')];
    }),
  );
  return {
    id: 'preview',
    name: field.target === 'BILL' && !field.objectRef?.nameFieldId ? '001' : '示例' + field.name,
    number: '001',
    properties,
  };
}

/** 仅从当前草稿生成可用于验证条件的引用示例，预览不查业务资料。 */
export function ruleReferenceExamples(definition: BillDefinition) {
  const fields = new Map(
    definition.entities.flatMap((entity) =>
      entity.fields.filter(isReference).map((field) => [field.id, field] as const),
    ),
  );
  const examples = new Map<string, BillOption[]>();
  for (const rule of definition.rules ?? []) {
    if (!rule.enabled) continue;
    for (const test of rule.conditions) {
      const field = fields.get(test.fieldId);
      const { property, literal } = test;
      if (
        !field ||
        test.otherId ||
        (test.operator !== 'EQ' && test.operator !== 'NE') ||
        (property !== 'number' && property !== 'name') ||
        typeof literal !== 'string' ||
        !literal
      )
        continue;
      const choices: BillOption[] = examples.get(field.id) ?? [sampleReference(field)];
      if (choices.some((item) => item[property] === literal)) continue;
      choices.push({
        ...choices[0]!,
        id: 'preview-' + property + '-' + literal,
        number: property === 'number' ? literal : 'EX' + choices.length,
        name: property === 'name' ? literal : '示例' + field.name + '（' + literal + '）',
      });
      examples.set(field.id, choices);
    }
  }
  return examples;
}

export function referenceExamplePage(
  field: BillField,
  choices: BillOption[] | undefined,
  pageNum: number,
  pageSize: number,
  keyword?: string,
) {
  const filter = keyword?.trim().toLowerCase();
  const candidates = choices ?? [sampleReference(field)];
  const rows = filter
    ? candidates.filter(
        (item) =>
          item.name.toLowerCase().includes(filter) || item.number?.toLowerCase().includes(filter),
      )
    : candidates;
  return { records: rows.slice((pageNum - 1) * pageSize, pageNum * pageSize), total: rows.length };
}

function exampleRow(entity: BillEntity, today: string) {
  return {
    values: Object.fromEntries(
      entity.fields.map((field) => [field.key, exampleValue(field, today)]),
    ),
    labels: Object.fromEntries(
      entity.fields.filter(isReference).flatMap((field) => {
        const key = field.key + (field.type === 'MULTI_REFERENCE' ? '.preview' : '');
        const item = sampleReference(field, today);
        return [
          [key, item.name],
          [key + '.name', item.name],
          [key + '.number', item.number],
          ...Object.entries(item.properties).map(([id, value]) => [key + '.' + id, value]),
        ];
      }),
    ),
  };
}

/** 仅用于设计会话，不需要可访问的业务单据或基础资料。 */
export function sample(definition: BillDefinition, today: string): BillRecord {
  return {
    id: 'preview',
    number: numberingExample(definition.numbering) || 'PREVIEW-001',
    ...(definition.masterData
      ? { enabled: true }
      : { bizDate: today, billStatus: StandardBillStatus.SAVED }),
    version: 0,
    ...exampleRow(definition.entities[0]!, today),
    entries: Object.fromEntries(
      definition.entities
        .slice(1)
        .map((entity) => [entity.key, [{ id: entity.id, ...exampleRow(entity, today) }]]),
    ),
  };
}
