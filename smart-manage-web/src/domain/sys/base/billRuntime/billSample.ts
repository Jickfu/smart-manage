import { StandardBillStatus } from '@/domain/common/bill/billStatus';
import { isReference } from './billValues';
import type { BillDefinition, BillEntity, BillField, BillRecord } from './types';

function exampleValue(field: BillField, today: string) {
  const option = field.options?.find((item) => !item.disabled)?.value;
  switch (field.type) {
    case 'BOOLEAN':
      return true;
    case 'DATE':
      return today;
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

function exampleRow(entity: BillEntity, today: string) {
  return {
    values: Object.fromEntries(
      entity.fields.map((field) => [field.key, exampleValue(field, today)]),
    ),
    labels: Object.fromEntries(
      entity.fields.filter(isReference).flatMap((field) => {
        const key = field.key + (field.type === 'MULTI_REFERENCE' ? '.preview' : '');
        return [
          [key, '示例' + field.name],
          [key + '.name', '示例' + field.name],
          [key + '.number', '001'],
        ];
      }),
    ),
  };
}

/** 仅用于设计会话，不需要可访问的业务单据或基础资料。 */
export function sample(definition: BillDefinition, today: string): BillRecord {
  return {
    id: 'preview',
    number: 'PREVIEW-001',
    bizDate: today,
    version: 0,
    billStatus: StandardBillStatus.SAVED,
    ...exampleRow(definition.entities[0]!, today),
    entries: Object.fromEntries(
      definition.entities
        .slice(1)
        .map((entity) => [entity.key, [{ id: entity.id, ...exampleRow(entity, today) }]]),
    ),
  };
}
