import { normalizeDateTimeText } from '@/domain/common/component/beijingTime';
import { useUserStore } from '@/stores/user';
import { standardBillStatusCatalog } from '@/domain/common/bill/billStatus';
import { baseReferenceProperties } from './fieldTypes';
import type { BillCommand } from './api';
import type {
  BillDefinition,
  BillEntity,
  BillField,
  BillOption,
  BillReferenceProperty,
  BillRecord,
  BillRow,
  BillValues,
  BillVersion,
} from './types';

type LinkedRow = Pick<BillRow, 'id' | 'clientKey' | 'parentRowId' | 'parentRowKey'>;

export function belongs(row: LinkedRow | undefined, parent: LinkedRow | undefined) {
  return parent?.id
    ? parent.id === row?.parentRowId
    : !!parent?.clientKey && parent.clientKey === row?.parentRowKey;
}

export function isReference(field: BillField) {
  return ['USER', 'ORG', 'BASIC', 'REFERENCE', 'MULTI_REFERENCE'].includes(field.type);
}

/** 本地授权独立于发布版本，同一版本刷新权限时也要重置旧的列表筛选、选择并阻断旧编辑快照。 */
export function fieldAccessKey(definition: BillDefinition) {
  return JSON.stringify(
    definition.entities.flatMap((entity) =>
      entity.fields.flatMap((field) => (field.access ? [[field.id, field.access]] : [])),
    ),
  );
}

/** 设计器和运行时共用同一组公开属性。引用不继续展开目标对象内的引用或明细。 */
export function referenceProperties(field: BillField): BillReferenceProperty[] {
  if (!isReference(field)) return [];
  return [
    ...baseReferenceProperties,
    ...(field.target === 'BILL' ? (field.objectRef?.properties ?? []) : []),
  ];
}

/** 引用变化时仅带出当前选择提供的属性，空值不能退回旧选择的文字。 */
export function referenceValue(option: unknown, property?: string | null) {
  if (!option || typeof option !== 'object' || !property) return null;
  const item = option as BillOption;
  if (property === 'id' || property === 'number' || property === 'name') {
    return item[property] || null;
  }
  return item.properties?.[property] ?? null;
}

/** 复制到其他参照字段时只传 ID，按目标的名称字段、过滤和勾选属性重新解析。 */
export function unresolvedReference(value: unknown) {
  const raw = rawValue(value);
  if (isEmpty(raw)) return null;
  const convert = (id: unknown) => ({ id: String(id), name: '' });
  return Array.isArray(raw) ? raw.map(convert) : convert(raw);
}

/** undefined 保留给尚待解析的属性，null 表示用户清空或属性本身为空。 */
export function initialReferenceValue(value: unknown, property?: string | null) {
  const source = value as BillOption | null;
  const result = referenceValue(source, property);
  if (source && result == null && (!source.name || !source.number)) return undefined;
  return result;
}

/** 带入的属性使用对象契约的文本值，接收控件仍按本单字段类型读写。 */
export function carriedValue(target: BillField, source: unknown) {
  const value = initialReferenceValue(source, target.rules?.referenceProperty);
  if (value == null) return value;
  if (target.type === 'BOOLEAN') return value === 'true';
  if (target.type === 'DATETIME') return normalizeDateTimeText(value) ?? value;
  return value;
}

/** 参照表格和列表列共用展示格式。流程、过滤与带出仍使用原始值。 */
export function referencePropertyLabel(
  field: BillField,
  property: string,
  value?: string | null,
  type?: string,
  options?: BillField['options'],
) {
  if (!value) return '';
  if (property === 'billStatus') return standardBillStatusCatalog.get(value)?.label ?? value;
  const attr = field.objectRef?.properties.find((item) => item.id === property);
  if ((type ?? attr?.type) === 'DATETIME') return normalizeDateTimeText(value) ?? value;
  if ((type ?? attr?.type) === 'BOOLEAN' && (value === 'true' || value === 'false'))
    return value === 'true' ? '是' : '否';
  if (type === 'ENUM') return options?.find((choice) => choice.value === value)?.label ?? value;
  return value;
}

export function isMultiple(field: BillField) {
  return field.type === 'MULTI_ENUM' || field.type === 'MULTI_REFERENCE';
}

export function isEnum(field: BillField) {
  return field.type === 'ENUM' || field.type === 'MULTI_ENUM';
}

export function isCalculatedField(definition: BillDefinition, fieldId: string): boolean {
  return !!definition.rules?.some(
    (rule) => rule.enabled && rule.action === 'ASSIGN' && rule.targetId === fieldId,
  );
}

export function rawValue(value: unknown): unknown {
  if (Array.isArray(value)) return value.map(rawValue);
  return value && typeof value === 'object' && 'id' in value ? value.id : value;
}

export function referenceLabel(field: BillField, item: Partial<BillOption>) {
  const display = field.rules?.display;
  const suffix = item.disabled ? '（已停用）' : '';
  if (display === 'both' && item.number && item.number !== item.name)
    return [item.number, item.name].filter(Boolean).join(' · ') + suffix;
  return ((display === 'number' && item.number) || item.name || item.id || '') + suffix;
}

// 对齐后端 String.isBlank()。JS trim 会额外删除网页粘贴的不换行空格和 BOM，且不识别分隔控制符。
function isBlankText(text: string) {
  for (const character of text) {
    if (character >= '\u001c' && character <= '\u001f') continue;
    if (character.trim() || /[\u00a0\u2007\u202f\ufeff]/.test(character)) return false;
  }
  return true;
}

export function isEmpty(value: unknown) {
  return (
    value == null ||
    (typeof value === 'string' && isBlankText(value)) ||
    (Array.isArray(value) && !value.length)
  );
}

export function referenceOption(field: BillField, row: BillRow, id: string): BillOption {
  const labels = row.labels;
  const key = Array.isArray(row.values[field.key]) ? field.key + '.' + id : field.key;
  return {
    id,
    number: labels?.[key + '.number'],
    ...(labels?.[key + '.disabled'] === 'true' ? { disabled: true } : {}),
    name: labels?.[key + '.name'] || labels?.[key] || (field.target === 'BILL' ? '引用已失效' : id),
    ...(field.objectRef && labels
      ? {
          properties: Object.fromEntries(
            field.objectRef.properties.map(({ id }) => [id, labels[key + '.' + id] ?? null]),
          ),
        }
      : {}),
  };
}

export function displayItem(field: BillField, row: BillRow, id: string) {
  return isReference(field)
    ? referenceLabel(field, referenceOption(field, row, id))
    : (field.options?.find((option) => option.value === id)?.label ?? id);
}

export function displayValue(field: BillField, row: BillRow) {
  const value = row.values[field.key];
  if (isEmpty(value)) return '';
  if (isEnum(field) || isReference(field)) {
    const items = Array.isArray(value) ? value : [String(value)];
    return items.map((id) => displayItem(field, row, id)).join('、');
  }
  if (typeof value === 'boolean') return value ? '是' : '否';
  return String(value);
}

/** 新行初始化和不可编辑字段的还原共用取值逻辑。同行来源由调用方按依赖顺序提供。 */
export function initialFieldValue(
  field: BillField,
  bizDate: string | undefined,
  read: (fieldId: string) => unknown,
): unknown {
  const rules = field.rules;
  if (rules?.sumFieldId) return '0';
  if (rules?.defaultSource === 'BIZ_DATE') return bizDate ?? null;
  if (rules?.defaultSource === 'FIELD') {
    const value = read(rules.defaultFieldId ?? '');
    if (value === undefined) return undefined;
    return field.target === 'BILL' ? unresolvedReference(value) : value;
  }
  if (rules?.defaultSource === 'REFERENCE')
    return carriedValue(field, read(rules.defaultFieldId ?? ''));
  if (rules?.defaultSource === 'USER' || rules?.defaultSource === 'ORG') {
    const user = useUserStore.getState().userInfo;
    if (rules.defaultSource === 'USER' && user)
      return { id: user.id, name: user.name, number: user.number };
    if (rules.defaultSource === 'ORG' && user?.currentOrgId)
      return { id: user.currentOrgId, name: user.currentOrgName };
    return null;
  }
  const value = rules?.defaultValue;
  if (!isReference(field) || isEmpty(value)) return value ?? null;
  return unresolvedReference(value);
}

/** 复用字段规则的只读渲染与原值恢复。保护只针对本次打开的单据，不修改缓存中的定义。 */
export function billEditorDefinition(
  definition: BillDefinition,
  lockedFields?: string[] | null,
): BillDefinition {
  const owner = definition.dataPolicy?.selfField;
  if (!owner && !lockedFields?.length) return definition;
  const [head, ...entries] = definition.entities;
  if (!head) return definition;
  const fields = head.fields.map((field): BillField => {
    if (field.id === owner) {
      return { ...field, rules: { ...field.rules, defaultSource: 'USER', readOnly: true } };
    }
    if (lockedFields?.includes(field.id)) {
      return { ...field, rules: { ...field.rules, readOnly: true } };
    }
    return field;
  });
  return { ...definition, entities: [{ ...head, fields }, ...entries] };
}

/** Form 内引用保存显示值，其他字段保持文本或布尔类型，避免 bigint 或金额经过 JS 浮点。 */
export function formValuesFor(
  entity: BillEntity,
  source?: BillRow,
  bizDate?: string,
  definition?: BillDefinition,
): Record<string, unknown> {
  const values: Record<string, unknown> = {};
  const visiting = new Set<string>();
  function resolve(field: BillField): unknown {
    if (field.access === 'HIDDEN') return undefined;
    if (Object.hasOwn(values, field.key)) return values[field.key];
    const upstream =
      field.rules?.defaultSource === 'REFERENCE' &&
      entity.key !== 'head' &&
      !entity.fields.some((other) => other.id === field.rules?.defaultFieldId);
    // 等表单挂载后读取单头。这里不进入递归栈，否则后续同行字段再读取它会误判为循环并写入空值。
    if (!source && upstream) return undefined;
    if (visiting.has(field.id)) return null;
    visiting.add(field.id);
    let value: unknown = source
      ? source.values[field.key]
      : initialFieldValue(field, bizDate, (id) => {
          // 同行默认值等上游计算完成后再取一次。null 已有清空语义，不能用作等待标记。
          if (definition && isCalculatedField(definition, id)) return undefined;
          const from = entity.fields.find((other) => other.id === id);
          return from && resolve(from);
        });
    if (source && isReference(field) && !isEmpty(value)) {
      const convert = (item: string) => referenceOption(field, source, item);
      value = Array.isArray(value) ? value.map(convert) : convert(String(value));
    }
    values[field.key] = source ? (value ?? null) : value;
    return values[field.key];
  }
  entity.fields.forEach(resolve);
  return values;
}

export function initialBillValues(
  definition: BillDefinition,
  today: string | undefined,
  detail?: BillRecord,
  treeNodeId?: string,
) {
  const [head, ...tables] = definition.entities;
  const values = formValuesFor(head!, detail, today, definition);
  const master = definition.masterData;
  if (master?.structure === 'GROUPED' && treeNodeId && !detail) {
    const group = head!.fields.find((field) => field.id === master.groupFieldId);
    if (group && !group.access) values[group.key] = unresolvedReference(treeNodeId);
  }
  return {
    number: detail?.number,
    ...(master
      ? { parentId: detail?.parentId ?? treeNodeId }
      : { bizDate: detail?.bizDate ?? today }),
    values,
    entries: Object.fromEntries(
      tables.map((entity) => [
        entity.key,
        (detail?.entries[entity.key] ?? []).map((row) => ({
          id: row.id,
          ...(row.parentRowId ? { parentRowId: row.parentRowId } : {}),
          ...(row.clientKey ? { clientKey: row.clientKey } : {}),
          ...(row.parentRowKey ? { parentRowKey: row.parentRowKey } : {}),
          values: formValuesFor(entity, row),
        })),
      ]),
    ),
  };
}

function commandValues(
  definition: BillDefinition,
  entity: BillEntity,
  formValues: Record<string, unknown> | undefined,
  rowId?: string,
): BillValues {
  // 新行的同行默认值可能仍在等待引用或服务端计算。只省略未赋值的字段，已手填或清空的值照常提交。
  function awaitingDefault(field: BillField): boolean {
    if (formValues?.[field.key] !== undefined) return false;
    const rules = field.rules;
    if (rules?.defaultSource === 'REFERENCE') return true;
    if (rowId || rules?.defaultSource !== 'FIELD') return false;
    const source = entity.fields.find((item) => item.id === rules.defaultFieldId);
    return !!source && (isCalculatedField(definition, source.id) || awaitingDefault(source));
  }
  return Object.fromEntries(
    entity.fields
      // 权限只读不同于界面规则锁定，后端按原记录或默认值补齐，不能把空值作为覆盖命令。
      .filter((field) => !field.access && !awaitingDefault(field))
      .map((field) => {
        const raw = formValues?.[field.key];
        const value = rawValue(raw);
        if (isMultiple(field)) return [field.key, Array.isArray(value) ? value.map(String) : []];
        return [
          field.key,
          isEmpty(value) ? null : field.type === 'BOOLEAN' ? value === true : String(value),
        ];
      }),
  );
}

/** 按定义逐个构造完整写命令，不回传控件说明、显示列或状态。 */
export function buildBillCommand(
  definition: BillDefinition,
  published: BillVersion & { expectedOrgId: string },
  values: Record<string, unknown>,
  detail?: BillRecord,
): BillCommand {
  const [head, ...tables] = definition.entities;
  const inputs = values.entries as
    | Record<
        string,
        (Pick<BillRow, 'id' | 'clientKey' | 'parentRowId' | 'parentRowKey'> & {
          values?: Record<string, unknown>;
        })[]
      >
    | undefined;
  return {
    ...published,
    id: detail?.id,
    version: detail?.version,
    ...(definition.masterData
      ? {
          number:
            definition.automaticNumber || definition.numbering
              ? detail?.number
              : String(values.number ?? '').trim(),
          parentId:
            definition.masterData.structure === 'TREE'
              ? String(values.parentId ?? '') || null
              : undefined,
        }
      : { bizDate: String(values.bizDate) }),
    ...(definition.attachments
      ? {
          attachmentIds: values.attachmentIds as BillCommand['attachmentIds'],
          attachmentUploadSessions:
            values.attachmentUploadSessions as BillCommand['attachmentUploadSessions'],
        }
      : {}),
    values: commandValues(definition, head!, values.values as Record<string, unknown>, detail?.id),
    entries: Object.fromEntries(
      tables.map((entity) => [
        entity.key,
        (inputs?.[entity.key] ?? []).map((row) => ({
          id: row.id,
          ...(row.clientKey && !row.id ? { clientKey: row.clientKey } : {}),
          ...(entity.parentEntryId && row.parentRowId ? { parentRowId: row.parentRowId } : {}),
          ...(entity.parentEntryId && row.parentRowKey ? { parentRowKey: row.parentRowKey } : {}),
          values: commandValues(definition, entity, row.values, row.id),
        })),
      ]),
    ),
  };
}

/** 提交必填独立于保存必填，暂存允许继续补齐信息。 */
export function missingSubmitField(definition: BillDefinition, command: BillCommand) {
  for (const entity of definition.entities) {
    const rows = entity.key === 'head' ? [command] : (command.entries[entity.key] ?? []);
    for (const [index, row] of rows.entries()) {
      const field = entity.fields.find(
        (item) =>
          !item.access &&
          item.rules?.submitRequired &&
          isEmpty(row.values[item.key]) &&
          !(item.rules.defaultSource === 'FIELD' && !Object.hasOwn(row.values, item.key)) &&
          !isCalculatedField(definition, item.id),
      );
      if (field)
        return (
          (entity.key === 'head' ? '' : entity.name + '第' + (index + 1) + '行的') +
          field.name +
          '在提交时不能为空'
        );
    }
  }
  if (definition.attachments?.requiredOnSubmit && !command.attachmentIds?.length)
    return '请上传' + definition.attachments.title;
}
