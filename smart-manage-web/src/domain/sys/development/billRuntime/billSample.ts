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

interface ExampleKey {
  id: string;
  number: string;
  name?: string;
}
const firstExample = { id: 'preview', number: '001' };

export function sampleReference(
  field: BillField,
  today: string = beijingNow().format(DATE_FORMAT),
  example: ExampleKey = firstExample,
) {
  const { id, number } = example;
  const suffix = id === firstExample.id ? '' : '（' + number + '）';
  const name =
    example.name ??
    (field.target === 'BILL' && !field.objectRef?.nameFieldId
      ? number
      : '示例' + field.name + suffix);
  const properties = Object.fromEntries(
    (field.objectRef?.properties ?? []).map((property) => {
      if (property.id === 'billStatus') return [property.id, StandardBillStatus.SAVED];
      if (property.id === 'field:' + field.objectRef?.nameFieldId) return [property.id, name];
      const value =
        property.type === 'ENUM' || property.type === 'TEXT'
          ? '示例' + property.name + suffix
          : exampleValue(property, today);
      return [property.id, String(value ?? '')];
    }),
  );
  return { id, name, number, properties };
}

/** 同一来源的引用复制只传标识。按业务对象或资料分类共享样例，名称和带出属性按目标引用设置生成。 */
export function ruleReferenceExamples(
  definition: BillDefinition,
  today = beijingNow().format(DATE_FORMAT),
) {
  const fields = definition.entities.flatMap((entity) => entity.fields.filter(isReference));
  const objects = new Map<string, ExampleKey[]>();
  const choices = new Map<string, ExampleKey[]>();
  for (const field of fields) {
    const source = JSON.stringify([
      field.target ?? field.type,
      field.objectRef?.objectKey,
      field.category,
    ]);
    const group = objects.get(source) ?? [firstExample];
    objects.set(source, group);
    choices.set(field.id, group);
  }
  for (const rule of definition.rules ?? []) {
    if (!rule.enabled) continue;
    for (const test of rule.conditions) {
      const group = choices.get(test.fieldId);
      const { property, literal } = test;
      if (
        !group ||
        test.otherId ||
        (test.operator !== 'EQ' && test.operator !== 'NE') ||
        (property !== 'number' && property !== 'name') ||
        typeof literal !== 'string' ||
        !literal
      )
        continue;
      if (group.some((item) => item[property] === literal)) continue;
      group.push({
        id: 'preview-' + property + '-' + literal,
        number: property === 'number' ? literal : 'EX' + group.length,
        name: property === 'name' ? literal : undefined,
      });
    }
  }
  // 至少可改选一次，并能在不查询业务资料的情况下验证多选下限。
  for (const field of fields) {
    const group = choices.get(field.id)!;
    const count = Math.min(100, Math.max(2, field.rules?.minCount ?? 0));
    for (let index = 2; group.length < count; index++) {
      const number = String(index).padStart(3, '0');
      if (!group.some((item) => item.number === number))
        group.push({ id: 'preview-' + number, number });
    }
  }
  return new Map(
    fields.map((field) => [
      field.id,
      choices.get(field.id)!.map((example) => sampleReference(field, today, example)),
    ]),
  );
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
