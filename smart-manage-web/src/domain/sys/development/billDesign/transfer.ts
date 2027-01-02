import { usesPropertyFilters } from './listDesignModel';
import { readableListView } from '../billRuntime/listModel';
import { isEnum } from '../billRuntime/billValues';
import { getBillFormHandler } from '@/domain/common/registry/domainExtensions';
import { missingClientHandler } from '../billRuntime/clientHandler';
import type { BillDefinition } from '../billRuntime/types';
import { fieldGridColumns } from '@/domain/common/page/edit/fieldGridColumns';
import { containers, designIndex, fieldTypes, validCode } from './model';
import type { DesignCatalog } from './types';
import { acceptsDraftValue, canBindField, canCopyValue, canDefaultFrom } from './designOptions';
import { checkReferences, maxProperties, propertyType } from './referenceModel';
import { checkMasterData, readableMasterData } from './masterData';

import { checkCommands, isBillCommand } from './commands';
import { businessPlan, readableBusinessRules } from '../billRuntime/businessRules';
import { readableNumbering } from '../billRuntime/numbering';
import { readableSelection } from './selectionModel';

export function encodePackage(definition: BillDefinition) {
  return JSON.stringify({ schemaVersion: designVersion(definition), definition }, null, 2);
}

function designVersion(definition: BillDefinition) {
  if (
    definition.commands?.some(
      (command) =>
        command.handler === 'fillRemaining.v1' ||
        command.batchMode != null ||
        command.notifyAfterCommit != null ||
        command.steps != null,
    )
  )
    return 11;
  if (definition.entities.some((entity) => entity.parentEntryId != null)) return 10;
  if (
    usesPropertyFilters(definition) ||
    definition.entities.some((entity) =>
      entity.fields.some((field) => {
        const rules = field.rules;
        return (
          field.type === 'DATETIME' ||
          rules?.selection ||
          rules?.onlyEmpty != null ||
          (rules?.defaultSource === 'REFERENCE' &&
            (field.type === 'BOOLEAN' ||
              field.type === 'ENUM' ||
              !entity.fields.some((source) => source.id === rules.defaultFieldId)))
        );
      }),
    )
  )
    return definition.masterData ? 9 : 8;
  if (
    definition.rules ||
    definition.commands ||
    definition.plugins.some(
      (item) =>
        item.entityId != null ||
        /^(?:(?:form|list)\.(?:buttonClick|beforeOperation|afterOperation)|form\.(?:before|after)(?:AddRow|CopyRow|DeleteRow|MoveRow|Reference|Upload|RemoveAttachment))$/.test(
          item.event,
        ),
    )
  )
    return definition.masterData ? 7 : 6;
  const extended =
    definition.numbering ||
    definition.attachments ||
    definition.dataPolicy ||
    definition.sourceLockedFields;
  return (definition.masterData ? 3 : 2) + (extended ? 2 : 0);
}
function record(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function readableInput(input: unknown) {
  if (input == null) return true;
  if (!record(input)) return false;
  return (
    ['help', 'prefix', 'suffix', 'step', 'presentation'].every(
      (key) => input[key] == null || typeof input[key] === 'string',
    ) &&
    ['autoSize', 'showCount', 'groupDigits'].every(
      (key) => input[key] == null || typeof input[key] === 'boolean',
    ) &&
    (input.rows == null ||
      (typeof input.rows === 'number' &&
        Number.isInteger(input.rows) &&
        input.rows >= 1 &&
        input.rows <= 20))
  );
}

function readableRules(value: unknown) {
  if (value == null) return true;
  if (!record(value)) return false;
  const text = (item: unknown) => item == null || typeof item === 'string';
  const scalar = (item: unknown) => text(item) || typeof item === 'boolean';
  const initial = value.defaultValue;
  if (
    !scalar(initial) &&
    !(Array.isArray(initial) && initial.every((item) => typeof item === 'string'))
  )
    return false;
  if (
    ![
      'min',
      'max',
      'minFieldId',
      'maxFieldId',
      'defaultSource',
      'defaultFieldId',
      'referenceProperty',
      'sumFieldId',
      'display',
    ].every((key) => text(value[key]))
  )
    return false;
  if (
    !['minLength', 'minCount', 'maxCount'].every(
      (key) => value[key] == null || Number.isInteger(value[key]),
    )
  )
    return false;
  if (
    !['hidden', 'readOnly', 'submitRequired', 'onlyEmpty'].every(
      (key) => value[key] == null || typeof value[key] === 'boolean',
    )
  )
    return false;
  // 公开表单运行时生成的依赖摘要不能覆盖设计稿中的条件来源。
  if (value.selectionInputs != null || value.selectionForList != null) return false;
  const filter = value.filter;
  if (value.selection != null && (filter != null || !readableSelection(value.selection)))
    return false;
  if (
    filter != null &&
    (!record(filter) ||
      !['attribute', 'operator', 'fieldId', 'value'].every((key) => text(filter[key])))
  )
    return false;
  return ['visibleWhen', 'requiredWhen', 'readOnlyWhen'].every((key) => {
    const condition = value[key];
    return (
      condition == null ||
      (record(condition) &&
        safeKey(condition.fieldId) &&
        typeof condition.operator === 'string' &&
        scalar(condition.value))
    );
  });
}

// 业务键和插件参数会成为运行页表单路径，不能引用原型链。
function safeKey(value: unknown): value is string {
  return (
    typeof value === 'string' && !Object.hasOwn(Object.prototype, value) && value !== 'prototype'
  );
}

function readableObjectRef(ref: unknown) {
  if (
    !record(ref) ||
    (ref.leafOnly !== undefined && ref.leafOnly !== null && typeof ref.leafOnly !== 'boolean') ||
    typeof ref.objectKey !== 'string' ||
    ref.objectKey.length > 120 ||
    !/^[a-z][a-z0-9_]{0,39}\.[a-z][a-z0-9_]{0,39}\.[a-z][a-z0-9]*(?:[-_][a-z0-9]+)*$/.test(
      ref.objectKey,
    ) ||
    typeof ref.version !== 'number' ||
    !Number.isSafeInteger(ref.version) ||
    ref.version < 1 ||
    (ref.nameFieldId != null &&
      (!safeKey(ref.nameFieldId) || !/^[\w-]{1,80}$/.test(ref.nameFieldId))) ||
    !Array.isArray(ref.properties) ||
    ref.properties.length > maxProperties
  )
    return false;
  const ids = new Set<string>();
  for (const item of ref.properties) {
    if (
      !record(item) ||
      typeof item.id !== 'string' ||
      ids.has(item.id) ||
      typeof item.name !== 'string' ||
      item.name.length > 100 ||
      !item.name.trim() ||
      typeof item.type !== 'string' ||
      !propertyType(item.type)
    )
      return false;
    if (
      item.id === 'bizDate'
        ? item.type !== 'DATE'
        : item.id === 'billStatus'
          ? item.type !== 'TEXT'
          : !/^field:[\w-]{1,80}$/.test(item.id) || !safeKey(item.id.slice('field:'.length))
    )
      return false;
    ids.add(item.id);
  }
  return true;
}

// 文件和已保存的未完成草稿都可能来自其他客户端，进入可编辑树前先核对结构与绑定。
function readableBusinessSettings(
  value: Record<string, unknown>,
  head: BillDefinition['entities'][number],
  operations: string[],
) {
  const { attachments, dataPolicy, sourceLockedFields, masterData } = value;
  if (!readableNumbering(value.numbering, record(masterData) && masterData.scope === 'GLOBAL'))
    return false;
  if (masterData != null)
    return attachments == null && dataPolicy == null && sourceLockedFields == null;
  if (attachments != null) {
    if (
      !record(attachments) ||
      typeof attachments.title !== 'string' ||
      !attachments.title.trim() ||
      attachments.title.length > 100 ||
      !['collapsed', 'requiredOnSubmit', 'showUploader', 'showTime', 'allowRemark'].every(
        (key) => typeof attachments[key] === 'boolean',
      ) ||
      (attachments.requiredOnSubmit && !operations.includes('submit')) ||
      (attachments.maxCount != null &&
        (typeof attachments.maxCount !== 'number' ||
          !Number.isInteger(attachments.maxCount) ||
          attachments.maxCount < 1 ||
          attachments.maxCount > 100))
    )
      return false;
  }
  if (dataPolicy != null) {
    if (
      !record(dataPolicy) ||
      !Array.isArray(dataPolicy.actions) ||
      !dataPolicy.actions.length ||
      new Set(dataPolicy.actions).size !== dataPolicy.actions.length ||
      !dataPolicy.actions.every((action) => action === 'read' || operations.includes(action)) ||
      (dataPolicy.selfField != null &&
        !head.fields.some((field) => field.type === 'USER' && field.id === dataPolicy.selfField))
    )
      return false;
  }
  return (
    sourceLockedFields == null ||
    (Array.isArray(sourceLockedFields) &&
      new Set(sourceLockedFields).size === sourceLockedFields.length &&
      sourceLockedFields.every((id) =>
        head.fields.some((field) => field.id === id && acceptsDraftValue(field)),
      ))
  );
}

// 这里只校验安全展示所需的约束，物理存储、插件及发布权限仍由服务端验证。
export function readableDefinition(value: unknown): value is BillDefinition {
  return inspectDefinition(value);
}

function inspectDefinition(
  value: unknown,
  report?: (message: string) => void,
): value is BillDefinition {
  const ids = new Set<string>();
  function unique(id: unknown): id is string {
    if (!safeKey(id) || !/^[A-Za-z0-9_-]{1,80}$/.test(id) || ids.has(id)) return false;
    ids.add(id);
    return true;
  }
  if (
    !record(value) ||
    typeof value.name !== 'string' ||
    typeof value.objectKey !== 'string' ||
    !/^[a-z][a-z0-9_]{0,39}\.[a-z][a-z0-9_]{0,39}\.[a-z][a-z0-9_]{0,29}$/.test(value.objectKey) ||
    !validCode(value.objectKey.split('.')[2]!) ||
    !Array.isArray(value.entities) ||
    value.entities.length === 0 ||
    value.entities.length > 9 ||
    !Array.isArray(value.listFields) ||
    !readableBusinessRules(value.rules) ||
    (value.commands != null &&
      (!Array.isArray(value.commands) ||
        value.commands.length > 32 ||
        !value.commands.every(isBillCommand))) ||
    !Array.isArray(value.operations) ||
    !Array.isArray(value.plugins) ||
    value.plugins.length > 64
  )
    return false;
  const owners = new Map<string, string>();
  const entities = new Set<string>();
  for (const entity of value.entities) {
    if (
      !record(entity) ||
      !unique(entity.id) ||
      typeof entity.name !== 'string' ||
      !safeKey(entity.key) ||
      typeof entity.tableName !== 'string' ||
      (entity.parentEntryId != null &&
        (typeof entity.parentEntryId !== 'string' || !entities.has(entity.parentEntryId))) ||
      (entity.parentQuantityFieldId != null && typeof entity.parentQuantityFieldId !== 'string') ||
      (entity.quantityFieldId != null && typeof entity.quantityFieldId !== 'string') ||
      !Array.isArray(entity.fields) ||
      entity.fields.length > 100
    )
      return false;
    entities.add(entity.id);
    for (const field of entity.fields) {
      if (
        !record(field) ||
        !unique(field.id) ||
        typeof field.name !== 'string' ||
        !safeKey(field.key) ||
        typeof field.column !== 'string' ||
        typeof field.type !== 'string' ||
        !Object.hasOwn(fieldTypes, field.type) ||
        !readableRules(field.rules) ||
        (field.objectRef != null &&
          (field.target !== 'BILL' || !readableObjectRef(field.objectRef))) ||
        (field.target != null && typeof field.target !== 'string') ||
        (field.options != null &&
          (!Array.isArray(field.options) ||
            field.options.length > 500 ||
            field.options.some(
              (item) =>
                !record(item) ||
                typeof item.label !== 'string' ||
                typeof item.value !== 'string' ||
                (item.disabled != null && typeof item.disabled !== 'boolean'),
            ))) ||
        (field.category != null && typeof field.category !== 'string') ||
        (field.required != null && typeof field.required !== 'boolean') ||
        ['maxLength', 'precision', 'scale'].some(
          (key) => field[key] != null && !Number.isInteger(field[key]),
        )
      )
        return false;
      owners.set(field.id, entity.id);
    }
  }
  const head = value.entities[0].id;
  const master = value.masterData !== undefined && value.masterData !== null;
  if (master && (!readableMasterData(value.masterData) || value.entities.length !== 1))
    return false;
  if (value.objectKind !== undefined && value.objectKind !== (master ? 'MASTER_DATA' : 'BILL'))
    return false;
  const operations = master ? ['save', 'enable', 'disable'] : ['save', 'submit', 'delete'];
  if (
    !readableBusinessSettings(value, value.entities[0], value.operations) ||
    value.entities[0].key !== 'head' ||
    !value.operations.includes('save') ||
    (value.workflowEnabled !== undefined && typeof value.workflowEnabled !== 'boolean') ||
    (value.workflowEnabled && !value.operations.includes('submit')) ||
    !value.operations.every((key) => operations.includes(key)) ||
    (master && value.operations.length !== operations.length) ||
    new Set(value.operations).size !== value.operations.length ||
    !value.listFields.every((id) => owners.get(id) === head) ||
    new Set(value.listFields).size !== value.listFields.length
  )
    return false;
  for (const plugin of value.plugins) {
    if (
      !record(plugin) ||
      !unique(plugin.id) ||
      !safeKey(plugin.key) ||
      typeof plugin.event !== 'string' ||
      !(
        master
          ? /^(?:(?:form|list|save)\.[a-zA-Z][a-zA-Z0-9_]*|(?:enable|disable)\.(?:validate|afterWrite))$/
          : /^(?:form|list|save|submit|delete)\.[a-zA-Z][a-zA-Z0-9_]*$/
      ).test(plugin.event) ||
      (plugin.event.endsWith('Row')
        ? typeof plugin.triggerId !== 'string' ||
          plugin.triggerId === head ||
          !entities.has(plugin.triggerId)
        : plugin.event.endsWith('Reference')
          ? typeof plugin.triggerId !== 'string' || !owners.has(plugin.triggerId)
          : plugin.triggerId != null &&
            (plugin.event !== 'form.change' ||
              typeof plugin.triggerId !== 'string' ||
              !owners.has(plugin.triggerId))) ||
      (plugin.entityId != null &&
        (typeof plugin.entityId !== 'string' ||
          plugin.triggerId != null ||
          !/^(save|submit)\./.test(plugin.event) ||
          !value.entities.slice(1).some((entity) => entity.id === plugin.entityId))) ||
      typeof plugin.enabled !== 'boolean' ||
      !record(plugin.bindings) ||
      !Object.keys(plugin.bindings).every(safeKey) ||
      !Object.values(plugin.bindings).every(
        (id) =>
          typeof id === 'string' &&
          owners.get(id) ===
            (typeof plugin.triggerId === 'string'
              ? entities.has(plugin.triggerId)
                ? plugin.triggerId
                : owners.get(plugin.triggerId)
              : (plugin.entityId ?? head)),
      )
    )
      return false;
  }
  const bound = new Set<string>();
  let count = 0;
  function layout(node: unknown, depth: number, owner?: string): boolean {
    if (
      depth >= 12 ||
      ++count > 1500 ||
      !record(node) ||
      !unique(node.id) ||
      typeof node.type !== 'string' ||
      !readableInput(node.input) ||
      ['title', 'fieldId', 'entityId', 'placeholder', 'direction', 'justify', 'align'].some(
        (key) => node[key] != null && typeof node[key] !== 'string',
      ) ||
      ['valueFontSize', 'gap', 'grow', 'width', 'fontSize'].some(
        (key) => node[key] != null && !Number.isInteger(node[key]),
      ) ||
      ['collapsible', 'defaultCollapsed', 'fullWidth', 'multiline', 'bold', 'wrap'].some(
        (key) => node[key] != null && typeof node[key] !== 'boolean',
      ) ||
      (node.valueAlign != null && !['left', 'center', 'right'].includes(String(node.valueAlign))) ||
      [node.valueColor, node.valueBackground].some(
        (color) => color != null && (typeof color !== 'string' || !/^#[\da-f]{6}$/i.test(color)),
      ) ||
      (node.color != null &&
        (typeof node.color !== 'string' || !/^#[\da-f]{6}$/i.test(node.color))) ||
      (node.children != null && !Array.isArray(node.children))
    )
      return false;
    // 导入提示只使用校验过的稳定标识和内置属性名，不回显文件中的字段值或任意文本。
    if (
      node.maxColumns != null &&
      !fieldGridColumns.some((columns) => columns === node.maxColumns)
    ) {
      const kind = node.type === 'FieldPanel' ? containers.FieldPanel : '布局控件';
      report?.(
        kind + '（' + node.id + '）的最大列数 maxColumns 只能是 ' + fieldGridColumns.join('、'),
      );
      return false;
    }
    // 一列使用缺省值，整行由 fullWidth 表示，不能把面板列数直接用作字段跨列数。
    if (node.columnSpan != null && node.columnSpan !== 2 && node.columnSpan !== 3) {
      report?.('布局控件（' + node.id + '）的字段跨列数 columnSpan 只能是 2、3');
      return false;
    }
    if (node.type === 'Card' && depth !== 1) {
      report?.('卡片（' + node.id + '）只能放在根容器下');
      return false;
    }
    if (owner) {
      if (
        node.type !== 'Field' ||
        node.entityId != null ||
        typeof node.fieldId !== 'string' ||
        owners.get(node.fieldId) !== owner ||
        bound.has(node.fieldId) ||
        node.children?.length
      ) {
        report?.(
          '控件（' +
            node.id +
            '）须通过 fieldId 绑定实体（' +
            owner +
            '）中尚未使用的字段，不能包含子控件',
        );
        return false;
      }
      bound.add(node.fieldId);
      return true;
    }
    if (
      !Object.hasOwn(containers, node.type) ||
      node.fieldId != null ||
      (node.type !== 'EntryTable' && node.entityId != null) ||
      !Array.isArray(node.children) ||
      (depth === 0 && node.type !== 'Flex')
    )
      return false;
    let childOwner: string | undefined;
    if (node.type === 'FieldPanel') childOwner = head;
    if (node.type === 'EntryTable') {
      if (
        typeof node.entityId !== 'string' ||
        !entities.has(node.entityId) ||
        node.entityId === head ||
        bound.has(node.entityId)
      ) {
        report?.('分录表格（' + node.id + '）须通过 entityId 绑定尚未使用的分录实体');
        return false;
      }
      childOwner = node.entityId;
      bound.add(childOwner);
    }
    return node.children.every((child) => layout(child, depth + 1, childOwner));
  }
  return (
    layout(value.layout, 0) &&
    (value.listView == null || readableListView(value.listView, value as unknown as BillDefinition))
  );
}

export function decodePackage(
  text: string,
  report?: (message: string) => void,
): BillDefinition | undefined {
  let issue = '方案包格式或布局绑定无效，请选择设计器导出的 JSON 文件';
  try {
    const file: unknown = JSON.parse(text);
    if (
      record(file) &&
      inspectDefinition(file.definition, (message) => {
        issue = message;
      }) &&
      (file.schemaVersion === designVersion(file.definition) ||
        (file.schemaVersion === 1 && designVersion(file.definition) === 2)) &&
      (!file.definition.masterData || !checkMasterData(file.definition))
    )
      return file.definition;
  } catch {
    issue = '方案包 JSON 格式无效，请选择设计器导出的 JSON 文件';
  }
  report?.(issue);
}

export function checkBindings(definition: BillDefinition, catalog: DesignCatalog) {
  return (
    checkMasterData(definition) ??
    checkReferences(definition) ??
    businessPlan(definition).error ??
    checkCommands(definition, catalog) ??
    checkPluginBindings(definition, catalog)
  );
}

export function checkPluginBindings(definition: BillDefinition, catalog: DesignCatalog) {
  const fields = definition.entities.flatMap((entity) => entity.fields);
  for (const binding of definition.plugins) {
    const plugin = catalog.plugins.find((item) => item.key === binding.key);
    if (!plugin || !plugin.events.includes(binding.event))
      return '插件或事件不可用，请检查 ' + binding.key;
    if (
      !binding.event.startsWith('form.') &&
      !binding.event.startsWith('list.') &&
      !definition.operations.includes(binding.event.split('.')[0]!)
    )
      return '请先启用插件所属操作';
    if (Object.keys(binding.bindings).length !== plugin.parameters.length)
      return '请完整配置“' + plugin.name + '”的参数';
    for (const parameter of plugin.parameters) {
      const field = fields.find((item) => item.id === binding.bindings[parameter.key]);
      if (
        field &&
        binding.event.startsWith('list.') &&
        !(definition.listView
          ? definition.listView.columns.some((column) => column.path === field.id)
          : definition.listFields.includes(field.id))
      )
        return '请将“' + field.name + '”加入列表';
      if (!field || !parameter.types.includes(field.type))
        return '请为“' + plugin.name + '”配置' + parameter.name;
    }
    if (binding.enabled && missingClientHandler(binding.key, binding.event))
      return '当前前端未部署插件：' + plugin.name;
    if (binding.event.startsWith('form.')) {
      const handler = getBillFormHandler(binding.key);
      for (const name of handler?.writable ?? []) {
        const field = fields.find((item) => item.id === binding.bindings[name]);
        if (!field || !canBindField(definition, binding, name, field))
          return '请为“' + plugin.name + '”配置可写入的目标字段';
      }
    }
    if (
      binding.key === 'clearValue' &&
      (!binding.triggerId || binding.triggerId === binding.bindings.target)
    )
      return '请设置触发字段，且与清空目标不同';
    if (['copyEmpty', 'copyValue'].includes(binding.key)) {
      const source = fields.find((field) => field.id === binding.bindings.source);
      const target = fields.find((field) => field.id === binding.bindings.target);
      if (!source || !target || !canCopyValue(source, target))
        return '带出字段必须不同且类型和资料分类一致';
    }
  }
}

export function previewError(definition: BillDefinition, catalog: DesignCatalog) {
  if (!readableDefinition(definition)) return '单据结构或字段绑定无效，请核对布局与字段';
  if (!definition.name.trim())
    return definition.masterData ? '请填写基础资料名称' : '请填写单据名称';
  const index = designIndex(definition);
  const entities = new Set<string>();
  for (const entity of definition.entities) {
    if (
      !entity.name.trim() ||
      !/^[a-z][a-zA-Z0-9]{0,29}$/.test(entity.key) ||
      entities.has(entity.key)
    )
      return '实体名称或业务键有误，请核对“' + entity.name + '”';
    entities.add(entity.key);
    if (!entity.fields.length) return '请为“' + entity.name + '”添加字段';
    const used = new Set<string>();
    for (const field of entity.fields) {
      if (!index.bindings.has(field.id))
        return '请从实体中将“' + field.name + '”放入布局，或删除不用的字段';
      if (!field.name.trim() || !/^[a-z][a-zA-Z0-9]{0,29}$/.test(field.key) || used.has(field.key))
        return '字段名称或业务键有误，请核对“' + field.name + '”';
      used.add(field.key);
      if (
        isEnum(field) &&
        !field.options?.some((item) => !item.disabled && item.label.trim() && item.value.trim())
      )
        return '请为“' + field.name + '”添加枚举项';
      if (field.rules?.defaultSource === 'FIELD') {
        const source = entity.fields.find((other) => other.id === field.rules?.defaultFieldId);
        if (!source || !canDefaultFrom(field, source))
          return '请检查“' + field.name + '”的默认来源字段类型及可用选项';
      }
      if (['REFERENCE', 'MULTI_REFERENCE'].includes(field.type) && !field.target)
        return '请为“' + field.name + '”选择引用对象';
      if ((field.type === 'BASIC' || field.target === 'BASIC') && !field.category)
        return '请为“' + field.name + '”选择资料分类';
      if (
        field.type === 'DECIMAL' &&
        ((field.precision ?? 16) < (field.scale ?? 2) ||
          (field.scale ?? 2) < 0 ||
          (field.scale ?? 2) > 8)
      )
        return '请检查“' + field.name + '”的精度与小数位';
    }
  }
  return checkBindings(definition, catalog);
}
