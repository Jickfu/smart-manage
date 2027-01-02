import { StandardBillStatus } from '@/domain/common/bill/billStatus';
import { beijingNow, DATE_FORMAT } from '@/domain/common/component/beijingTime';
import { isEmpty, isReference } from './billValues';
import { numberingExample } from './numbering';
import { matchesSelection, selectionContext, selectionIds } from './referenceSelection';
import { visitSelection } from './referenceTerms';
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
  properties?: Record<string, string>;
}
const firstExample = { id: 'preview', number: '001' };

/** 用固定值构造可操作的候选。相反分支分别取样，避免停用规则或不成立分支覆盖成立时的属性。 */
function addFilterExamples(field: BillField, group: ExampleKey[]) {
  const selection = field.rules?.selection;
  if (!selection) return;
  const enabled = selection.branches?.filter((branch) => branch.enabled) ?? [];
  const alternatives = [undefined, ...enabled.filter((branch) => branch.elseGroup)];
  for (const alternative of alternatives) {
    const properties: Record<string, string> = {};
    const variant: ExampleKey = {
      id: 'preview-filter-' + field.id + '-' + group.length,
      number: 'EX' + group.length,
      properties,
    };
    // 在通用零值之外提供一条较大金额的样例，便于测试动态上下限。
    if (!alternative) {
      for (const property of field.objectRef?.properties ?? []) {
        if (property.type === 'DECIMAL' || property.type === 'INTEGER')
          properties[property.id] = '10000';
      }
    }
    const groups = [
      selection.base,
      ...enabled.map((branch) => (branch === alternative ? branch.elseGroup : branch.thenGroup)),
    ];
    for (const base of groups) {
      visitSelection({ base }, (term) => {
        if (term.operator === 'EMPTY' && term.attribute.startsWith('field:')) {
          properties[term.attribute] = '';
          return;
        }
        if (term.value == null || !['EQ', 'CONTAINS', 'PREFIX', 'GE', 'LE'].includes(term.operator))
          return;
        if (term.attribute === 'number' || term.attribute === 'name')
          variant[term.attribute] = term.value;
        else properties[term.attribute] = term.value;
      });
    }
    if (
      !group.some(
        (item) =>
          item.number === variant.number && !variant.name && !Object.keys(properties).length,
      )
    )
      group.push(variant);
  }
}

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
      const configured = example.properties?.[property.id];
      if (configured != null) return [property.id, configured];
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
    addFilterExamples(field, group);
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
  definition?: BillDefinition,
  filterValue?: unknown,
  scope?: 'LIST',
  references?: ReadonlyMap<string, BillOption[]>,
) {
  const filter = keyword?.trim().toLowerCase();
  const examples = choices ?? [sampleReference(field)];
  const selection = field.rules?.selection;
  let candidates = examples;
  if (selection && definition && (scope !== 'LIST' || selection.applyToList)) {
    const inputs = { ...(filterValue as Record<string, unknown>) };
    if (scope === 'LIST') {
      // 列表条件只传标识。属性按设计会话中同一字段的样例还原，不向后端请求真实资料。
      for (const id of selectionIds(field)) {
        const value = inputs[id];
        if (isEmpty(value) || Array.isArray(value)) return { records: [], total: 0 };
        if (typeof value === 'string') {
          inputs[id] = references?.get(id)?.find((option) => option.id === value) ?? value;
        }
      }
    }
    candidates = examples.filter((option) => matchesSelection(field, option, definition, inputs));
  }
  const rows = filter
    ? candidates.filter(
        (item) =>
          item.name.toLowerCase().includes(filter) || item.number?.toLowerCase().includes(filter),
      )
    : candidates;
  return { records: rows.slice((pageNum - 1) * pageSize, pageNum * pageSize), total: rows.length };
}

/** 校验时按当前行还原前提，记录命中的分支和未选原因，不把属性原值写入追踪信息。 */
export function previewSelections(
  definition: BillDefinition,
  values: Record<string, unknown>,
  examples: ReadonlyMap<string, BillOption[]>,
) {
  type Values = Record<string, unknown>;
  const head = (values.values ?? {}) as Values;
  const entries = (values.entries ?? {}) as Record<string, { values: Values }[]>;
  const trace: string[] = [];
  let issue: { path: (string | number)[]; message: string } | undefined;
  for (const entity of definition.entities) {
    const header = entity.key === 'head';
    const rows = header ? [{ values: head }] : (entries[entity.key] ?? []);
    for (const field of entity.fields) {
      if (!field.rules?.selection) continue;
      rows.forEach((entry, index) => {
        const row = entry?.values ?? {};
        const label =
          entity.name + (header ? '' : ' 第 ' + (index + 1) + ' 行') + ' / ' + field.name + ' · ';
        const selected = row[field.key];
        const items = (Array.isArray(selected) ? selected : [selected]).filter(Boolean);
        if (!items.length) {
          trace.push(label + '未选择，跳过候选校验');
          return;
        }
        const inputs = selectionContext(definition, entity, field, head, row, true);
        const details: string[] = [];
        const valid = items.every((item) => {
          const candidate =
            examples.get(field.id)?.find((example) => example.id === item.id) ?? item;
          return matchesSelection(field, candidate, definition, inputs, details);
        });
        trace.push(
          label + [...new Set(details), valid ? '符合候选条件' : '不符合候选条件'].join('，'),
        );
        if (!valid && !issue)
          issue = {
            path: header
              ? ['values', field.key]
              : ['entries', entity.key, index, 'values', field.key],
            message: label + '请按照当前候选条件重新选择',
          };
      });
    }
  }
  return { trace, issue };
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
      definition.entities.slice(1).map((entity) => [
        entity.key,
        [
          {
            id: entity.id,
            ...(entity.parentEntryId ? { parentRowId: entity.parentEntryId } : {}),
            ...exampleRow(entity, today),
          },
        ],
      ]),
    ),
  };
}
