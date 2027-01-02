import type { BillDefinition, BillField, MasterDataSettings } from '../billRuntime/types';
import { structures, masterScopes } from '../billRuntime/masterLabels';

/** 非分组资料导入包可以省略分组字段，服务端读回时该值为 null。 */
export function matchesMasterStructure(
  installed: MasterDataSettings,
  next: BillDefinition['masterData'],
) {
  return (
    installed.scope === next?.scope &&
    installed.structure === next.structure &&
    (installed.structure !== 'GROUPED' || installed.groupFieldId === next.groupFieldId)
  );
}

function mandatory(field: BillField) {
  const rules = field.rules;
  return (
    field.required &&
    !rules?.hidden &&
    !rules?.readOnly &&
    !rules?.visibleWhen &&
    !rules?.readOnlyWhen
  );
}

export function lookupCandidate(field: BillField) {
  return (
    field.key !== 'name' &&
    !field.target &&
    ['TEXT', 'INTEGER', 'DECIMAL', 'BOOLEAN', 'DATE', 'DATETIME', 'ENUM'].includes(field.type)
  );
}

/** 选择视图只声明额外开放的列，编码和名称由系统固定返回。 */
export function checkMasterData(definition: BillDefinition) {
  const master = definition.masterData;
  if (!master) return;
  const fields = definition.entities[0]!.fields;
  const name = fields.find((field) => field.key === 'name');
  if (!name || name.type !== 'TEXT' || !mandatory(name) || name.column !== 'name')
    return '基础资料需要必填的名称文本字段';
  if (master.structure === 'GROUPED') {
    const field = fields.find((item) => item.id === master.groupFieldId);
    if (
      !field ||
      !mandatory(field) ||
      field.type !== 'REFERENCE' ||
      field.target !== 'BILL' ||
      !field.objectRef
    )
      return '请为分组字段选择已发布的树形基础资料';
    if (field.rules?.filter || field.rules?.selection || field.objectRef.leafOnly)
      return '分组字段必须可见，且不能限制分类或仅选末级';
  } else if (master.groupFieldId != null) return '只有分组资料才能指定分组字段';
  if (fields.some((field) => field.key === 'enabled' || field.column === 'enabled'))
    return '启用状态是系统字段';
  const allowed = new Set(fields.filter(lookupCandidate).map((field) => field.id));
  if (master.lookupFields.some((id) => !allowed.has(id)))
    return '请从选择列移除失效字段或不支持的类型';
  if (
    fields.some((field) => field.rules?.submitRequired || field.rules?.defaultSource === 'BIZ_DATE')
  )
    return '基础资料不支持提交必填和业务日期默认值';
}

export function readableMasterData(value: unknown): value is MasterDataSettings {
  if (!value || typeof value !== 'object') return false;
  const settings = value as Partial<MasterDataSettings>;
  return (
    structures.some(({ value }) => value === settings.structure) &&
    masterScopes.some(({ value }) => value === settings.scope) &&
    (settings.groupFieldId === undefined ||
      settings.groupFieldId === null ||
      typeof settings.groupFieldId === 'string') &&
    Array.isArray(settings.lookupFields) &&
    settings.lookupFields.every((fieldId) => typeof fieldId === 'string') &&
    settings.lookupFields.length <= 20 &&
    new Set(settings.lookupFields).size === settings.lookupFields.length
  );
}
