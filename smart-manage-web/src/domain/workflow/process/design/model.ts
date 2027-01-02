import { generateUUID } from '@/utils';
import type { ApprovalFieldHint } from '@/domain/common/bill/approvalFields';
import { FLOW_SCHEMA_VERSION } from './types';
import type {
  FlowEdge,
  FlowModel,
  FlowNode,
  NodeType,
  Point,
  Condition,
  DetailAggregate,
  DetailRule,
  Business,
  BusinessFields,
  BusinessService,
  Draft,
  FieldType,
  Operator,
  Rule,
} from './types';

export const nodeNames: Record<NodeType, string> = {
  start: '开始',
  approval: '审批',
  gateway: '条件网关',
  manual: '人工',
  message: '消息',
  script: '脚本',
  service: '自动',
  end: '结束',
};
export const palette = [...(Object.keys(nodeNames) as NodeType[]), 'joint'] as const;
export type PaletteType = (typeof palette)[number];

/** 版本由服务端发布时固定。载入旧版本只能复制设计，不能把历史单据或服务版本写回草稿。 */
export function draftModel(source: FlowModel): FlowModel {
  const model = { ...source };
  delete model.approvalViewKey;
  delete model.businessRevision;
  model.nodes = source.nodes.map((node) => {
    const copy = { ...node };
    delete copy.serviceRevision;
    return copy;
  });
  return model;
}
/** 已有条件的旧连线可能未填写名称。仅给出可见入口，不改写已保存的模型。 */
export function edgeText(edge: FlowEdge) {
  return edge.label?.trim() || (edge.isDefault ? '缺省' : edge.condition ? '条件分支' : '');
}
export function createNode(type: PaletteType, point: Point): FlowNode {
  const joint = type === 'joint';
  return {
    id: generateUUID(),
    x: point.x,
    y: point.y,
    name: joint ? '会审' : nodeNames[type],
    type: joint ? 'approval' : type,
    ...(joint ? { mode: 'ALL' as const } : type === 'approval' ? { mode: 'FIRST' as const } : {}),
  };
}
export function createEdge(model: FlowModel, source: string, target: string): FlowEdge {
  const maxPriority = model.edges
    .filter((edge) => edge.source === source)
    .reduce((maximum, edge) => Math.max(maximum, edge.priority), 0);
  return {
    id: generateUUID(),
    source,
    target,
    label: '',
    priority: maxPriority + 1,
    isDefault: false,
  };
}
export function nodeSize(type: PaletteType) {
  if (type === 'start' || type === 'end') return { width: 82, height: 44 };
  if (type === 'gateway') return { width: 120, height: 80 };
  return { width: 146, height: 58 };
}

export function newDraft(): Draft {
  // X6 保存的是左上角坐标。宽度不同的开始、审批和结束节点要按中心线对齐。
  const columnNode = (type: NodeType, top: number) =>
    createNode(type, { x: 160 - nodeSize(type).width / 2, y: top });
  const model: FlowModel = {
    schemaVersion: FLOW_SCHEMA_VERSION,
    nodes: [columnNode('start', 40), columnNode('approval', 160), columnNode('end', 294)],
    edges: [],
    variables: [],
  };
  model.edges = [
    createEdge(model, model.nodes[0]!.id, model.nodes[1]!.id),
    createEdge(model, model.nodes[1]!.id, model.nodes[2]!.id),
  ];
  return { name: '', code: '', businessType: '', model };
}
// 引擎允许单个判断作为根条件或明细过滤条件，编辑器始终从条件组开始编辑。
function normalizeCondition(condition: Condition | Rule | DetailRule): Condition {
  const group: Condition = 'rules' in condition ? condition : { logic: 'AND', rules: [condition] };
  return {
    ...group,
    rules: group.rules.map((rule) => {
      if ('rules' in rule) return normalizeCondition(rule);
      // 接口接受数字常量，编辑控件使用文本，数字 0 也须在预览和校验中保留。
      const leaf = rule.value == null ? rule : { ...rule, value: String(rule.value) };
      return 'collection' in leaf && leaf.filter
        ? { ...leaf, filter: normalizeCondition(leaf.filter) }
        : leaf;
    }),
  };
}
export function parseCondition(source: string): Condition {
  return normalizeCondition(JSON.parse(source));
}
export function hasAutomation(model: FlowModel) {
  return model.nodes.some(
    (node) =>
      node.type === 'script' ||
      node.type === 'service' ||
      node.messageTemplate ||
      node.enterMessageTemplate ||
      node.leaveMessageTemplate,
  );
}
export function parseModel(source: string): FlowModel | null {
  try {
    const model = JSON.parse(source) as FlowModel;
    // 旧版和未标记版本的服务绑定由后端统一升级后下发，客户端只读取当前格式。
    if (
      model.schemaVersion !== FLOW_SCHEMA_VERSION ||
      !Array.isArray(model.nodes) ||
      !Array.isArray(model.edges) ||
      (model.variables != null && !Array.isArray(model.variables)) ||
      !model.nodes.every(
        (node) =>
          Object.hasOwn(nodeNames, node.type) &&
          typeof node.id === 'string' &&
          typeof node.name === 'string' &&
          Number.isFinite(node.x) &&
          Number.isFinite(node.y),
      )
    )
      return null;
    const ids = new Set(model.nodes.map((node) => node.id));
    const cells = new Set(ids);
    if (ids.size !== model.nodes.length) return null;
    for (const edge of model.edges) {
      if (
        typeof edge.id !== 'string' ||
        cells.has(edge.id) ||
        !ids.has(edge.source) ||
        !ids.has(edge.target) ||
        (edge.vertices != null &&
          (!Array.isArray(edge.vertices) ||
            !edge.vertices.every((point) => Number.isFinite(point.x) && Number.isFinite(point.y))))
      )
        return null;
      cells.add(edge.id);
      // 单出线可省略优先级。之后新增分支也要能取得有效的下一个优先级。
      edge.priority ??= 0;
      edge.label ??= '';
      edge.isDefault ??= false;
      if (edge.condition) edge.condition = normalizeCondition(edge.condition);
    }
    return model;
  } catch {
    return null;
  }
}
export const operators: Record<Operator, string> = {
  EQ: '等于',
  NE: '不等于',
  GT: '大于',
  GE: '大于等于',
  LT: '小于',
  LE: '小于等于',
  EMPTY: '为空',
  NOT_EMPTY: '不为空',
};
export interface FieldChoice {
  label: string;
  value: string;
  type: FieldType;
  hint?: ApprovalFieldHint;
}
export interface DetailChoice {
  value: string;
  label: string;
  fields: FieldChoice[];
}
export const detailAggregates: Record<DetailAggregate, string> = {
  ANY: '任一行满足',
  ALL: '全部行满足',
  COUNT: '行数',
  SUM: '合计',
  MIN: '最小值',
  MAX: '最大值',
};
export function availableDetails(business?: BusinessFields): DetailChoice[] {
  return Object.entries(business?.detailFields ?? {}).map(([collection, specification]) => ({
    value: collection,
    label: business?.detailLabels?.[collection] ?? collection,
    fields: Object.entries(specification).map(([value, type]) => ({
      value,
      type,
      label: business?.detailLabels?.[collection + '.' + value] ?? value,
      hint: business?.fieldHints?.[collection + '.' + value],
    })),
  }));
}
export function trialVariables(
  business: BusinessFields | undefined,
  samples: Record<string, string>,
) {
  const defaults = Object.fromEntries(
    Object.keys(business?.detailFields ?? {}).map((key) => [key, '[]']),
  );
  return { ...defaults, ...samples };
}
export function needsRowFilter(aggregate: DetailAggregate) {
  return aggregate === 'ANY' || aggregate === 'ALL';
}
export function isExtreme(aggregate: DetailAggregate) {
  return aggregate === 'MIN' || aggregate === 'MAX';
}
export function isEmptyComparison(operator?: string) {
  return operator === 'EMPTY' || operator === 'NOT_EMPTY';
}
export function detailPreview(rule: DetailRule, details: DetailChoice[]) {
  const detail = details.find((item) => item.value === rule.collection);
  const collection = detail?.label ?? rule.collection;
  const filter = rule.filter ? '（' + previewCondition(rule.filter, detail?.fields) + '）' : '';
  const aggregate = detailAggregates[rule.aggregate];
  if (needsRowFilter(rule.aggregate)) return collection + ' · ' + aggregate + filter;
  const field = detail?.fields.find((item) => item.value === rule.field)?.label ?? rule.field;
  return [
    collection + filter + '的' + (field ?? '') + aggregate,
    rule.operator && operators[rule.operator],
    rule.value,
  ]
    .filter(Boolean)
    .join(' ');
}
// 单据内容和人工意见由填写人控制，不能让这些输入直接决定办理人或消息收件人。
export function participantVariables(model: FlowModel) {
  const untrustedWrites = new Set(
    model.nodes.flatMap((node) => (node.type === 'manual' ? [node.output] : [node.serviceOutput])),
  );
  return (model.variables ?? []).filter(
    (variable) =>
      variable.key &&
      variable.type === 'TEXT' &&
      !variable.source &&
      !untrustedWrites.has(variable.key),
  );
}

export function assignedParticipantKeys(model: FlowModel) {
  return new Set(
    model.nodes.flatMap((node) => (node.participantVariable ? [node.participantVariable] : [])),
  );
}

export function noticeVariables(model: FlowModel) {
  const people = assignedParticipantKeys(model);
  return (model.variables ?? []).filter(
    (variable) =>
      variable.allowNotice &&
      /^[a-zA-Z][a-zA-Z0-9_]{0,63}$/.test(variable.key) &&
      !people.has(variable.key),
  );
}

function noticeError(node: FlowNode, allowed: Set<string>) {
  const fields =
    node.type === 'message' ? (['message'] as const) : (['enterMessage', 'leaveMessage'] as const);
  for (const field of fields) {
    const content = node[field] ?? '';
    if (field === 'message' && !content.trim()) return '请填写消息正文';
    if (content.length > 2000) return '消息正文最多2000个字符';
    if (!node[`${field}Template`]) continue;
    for (const fragment of content.split('${').slice(1)) {
      const end = fragment.indexOf('}');
      if (end < 0) return '消息模板中的变量缺少右花括号';
      const key = fragment.slice(0, end);
      if (!/^[a-zA-Z][a-zA-Z0-9_]{0,63}$/.test(key)) return '消息模板仅支持 ${变量编码}';
      if (!allowed.has(key))
        return '消息模板只能引用已允许通知的流程变量，不能引用人员变量：' + key;
    }
  }
}

export function outputVariables(model: FlowModel, node: FlowNode) {
  const blocked = node.type === 'manual' ? assignedParticipantKeys(model) : new Set<string>();
  const requestsService = node.type === 'script' && !!node.service;
  if (requestsService) {
    // 脚本输出是请求服务的布尔值，不能覆盖服务绑定的入参或返回变量。
    if (node.serviceOutput) blocked.add(node.serviceOutput);
    for (const input of Object.values(node.serviceInputs ?? {})) {
      if ('variable' in input) blocked.add(input.variable);
    }
  }
  return (model.variables ?? []).filter(
    (variable) =>
      variable.key && !blocked.has(variable.key) && (!requestsService || variable.type === 'TEXT'),
  );
}

export function availableFields(business?: BusinessFields, model?: FlowModel): FieldChoice[] {
  return [
    ...Object.entries(business?.conditionFields ?? {}).map(([value, type]) => ({
      value,
      type,
      label: '单据 · ' + (business?.conditionLabels?.[value] ?? value),
      hint: business?.fieldHints?.[value],
    })),
    ...(model?.variables ?? [])
      .filter((variable) => variable.key)
      .map((variable) => ({
        value: variable.key,
        type: variable.type,
        label: '变量 · ' + (variable.name || variable.key),
      })),
  ];
}
/** 仅格式化固定值。历史编码未匹配到当前选项时保留原文，便于核对旧版本。 */
export function constantLabel(hint: ApprovalFieldHint | undefined, value: string) {
  if (!value || (hint?.kind !== 'ENUM' && hint?.kind !== 'BOOLEAN')) return value;
  const option = hint.options.find((item) => item.value === value);
  if (!option) return value + '（未匹配）';
  return option.disabled ? option.label + '（已停用）' : option.label;
}
export function previewCondition(
  condition: Condition | undefined,
  fields: FieldChoice[] = [],
  details: DetailChoice[] = [],
): string {
  if (!condition?.rules.length) return '无附加限制';
  const name = (field: string) => fields.find((entry) => entry.value === field)?.label ?? field;
  return condition.rules
    .map((rule) => {
      if ('rules' in rule) return '(' + previewCondition(rule, fields, details) + ')';
      if ('collection' in rule) return detailPreview(rule, details);
      const left = fields.find((entry) => entry.value === rule.field);
      // 文本常量可能恰好是字段名称或一整段规则，须和字段引用区分。
      const literal =
        rule.value != null && (left?.type === 'TEXT' || (!left && !isDecimal(rule.value)))
          ? '“' + constantLabel(left?.hint, rule.value) + '”'
          : rule.value;
      const right = rule.valueField ? name(rule.valueField) : literal;
      return [left?.label ?? rule.field, operators[rule.operator], right].filter(Boolean).join(' ');
    })
    .join(condition.logic === 'AND' ? ' 且 ' : ' 或 ');
}
function isDecimal(value: string) {
  return value.length <= 100 && /^[-+]?[0-9]+(?:[.][0-9]+)?$/.test(value);
}
export function conditionError(
  condition?: Condition,
  fields?: FieldChoice[],
  details: DetailChoice[] = [],
): string | undefined {
  if (!condition) return;
  if (condition.rules.length === 0) return '请为条件组添加条件';
  for (const rule of condition.rules) {
    if ('rules' in rule) {
      const error = conditionError(rule, fields, details);
      if (error) return error;
      continue;
    }
    if ('collection' in rule) {
      const detail = details.find((item) => item.value === rule.collection);
      if (!detail) return '明细集合不可用：' + rule.collection;
      if (rule.filter) {
        // 仅把当前行的字段传给子条件，不能跨行引用表头、流程变量或其他明细。
        const error = conditionError(rule.filter, detail.fields);
        if (error) return detail.label + '：' + error;
      }
      if (needsRowFilter(rule.aggregate)) {
        if (!rule.filter) return '请设置同行判断条件';
        continue;
      }
      if (
        rule.aggregate !== 'COUNT' &&
        !detail.fields.some((field) => field.value === rule.field && field.type === 'NUMBER')
      )
        return '请选择要统计的数值明细字段';
      if (isExtreme(rule.aggregate) && isEmptyComparison(rule.operator)) continue;
      if (
        !rule.operator ||
        !['EQ', 'NE', 'LT', 'LE', 'GT', 'GE'].includes(rule.operator) ||
        !isDecimal(rule.value ?? '')
      )
        return '请为明细统计选择比较方式并填写十进制数';
      continue;
    }
    if (!rule.field) return '请填写完整的条件';
    const field = fields?.find((item) => item.value === rule.field);
    if (fields && !field) return '条件引用的字段不存在：' + rule.field;
    if (['EMPTY', 'NOT_EMPTY'].includes(rule.operator)) continue;
    if (!rule.value?.trim() && !rule.valueField) return '请填写完整的条件';
    if (field?.type === 'TEXT' && !['EQ', 'NE'].includes(rule.operator))
      return '文本字段仅能比较相等或不等';
    if (rule.valueField) {
      if (
        fields &&
        !fields.some((item) => item.value === rule.valueField && item.type === field?.type)
      )
        return '请选择同类型的比较字段';
    } else if (field?.type === 'NUMBER' && !isDecimal(rule.value ?? ''))
      return '请输入有效十进制数';
  }
}

/** 旧版只保存本单据内的服务编码。回显时限定提供方，禁止按同名公开服务猜测。 */
export function selectedService(business?: Business, value?: string) {
  if (!business || !value) return;
  const key = value.includes(':') ? value : business.key + ':' + value;
  return business.services?.find(
    (service) =>
      service.key === key && (!service.privateToDocument || service.owner === business.key),
  );
}

/** 服务输入可以读取单据表头；同节点的脚本输出在调用前尚不可用。 */
export function serviceInputFields(
  model: FlowModel,
  node: FlowNode,
  type: FieldType,
  business?: Business,
) {
  return availableFields(business, model).filter(
    (field) => field.type === type && field.value !== node.output,
  );
}

export function serviceOutputs(model: FlowModel, node: FlowNode, type: FieldType) {
  const protectedKeys = assignedParticipantKeys(model);
  return (model.variables ?? []).filter(
    (variable) =>
      variable.key &&
      variable.type === type &&
      variable.key !== node.output &&
      !protectedKeys.has(variable.key),
  );
}

function serviceError(
  model: FlowModel,
  node: FlowNode,
  service?: BusinessService,
  business?: Business,
) {
  if (node.type !== 'service' && !node.service) {
    if (node.serviceInputs || node.serviceOutput) return '配置服务参数前请先选择业务服务';
    return;
  }
  if (!service || !['service', 'script'].includes(node.type)) return '请选择当前业务授权的服务';
  if (node.service !== service.key) return '请重新选择业务服务并配置参数';
  const inputs = node.serviceInputs ?? {};
  if (Object.keys(inputs).some((key) => !service.inputs.some((input) => input.key === key)))
    return '业务服务的输入参数已变化，请重新配置';
  for (const parameter of service.inputs) {
    const binding = inputs[parameter.key];
    if (!binding || ('variable' in binding ? !binding.variable : !binding.value.trim())) {
      if (parameter.required) return '请配置输入参数“' + parameter.name + '”';
      continue;
    }
    if ('variable' in binding) {
      if (
        !serviceInputFields(model, node, parameter.type, business).some(
          (field) => field.value === binding.variable,
        )
      )
        return (
          '请为“' + parameter.name + '”选择同类型的单据字段或流程变量，不能引用本节点的脚本输出'
        );
    } else if (parameter.type === 'NUMBER' && !isDecimal(binding.value)) {
      return '输入参数“' + parameter.name + '”应为十进制数';
    }
  }
  if (!service.output) return node.serviceOutput ? '该服务没有输出参数' : undefined;
  if (node.output && node.serviceOutput === node.output) return '业务服务和脚本的输出变量不能相同';
  if (
    !serviceOutputs(model, node, service.output.type).some(
      (variable) => variable.key === node.serviceOutput,
    )
  )
    return '请为“' + service.output.name + '”选择同类型的输出变量，不能使用人员变量';
}

export function checkDraft(
  draft: Draft,
  business?: Business,
): { message: string; id?: string } | undefined {
  if (!draft.code.trim() || !draft.name.trim() || !draft.businessType)
    return { message: '请填写流程编码、名称并选择业务单据' };
  const { nodes, edges } = draft.model;
  const writes = new Map<string, string>();
  const keys = new Set<string>();
  for (const variable of draft.model.variables ?? []) {
    const key = variable.key;
    if (!/^[a-zA-Z][a-zA-Z0-9_]{0,63}$/.test(key))
      return { message: '变量编码以字母开头，仅可使用字母、数字和下划线，最多64个字符' };
    if (
      keys.has(key) ||
      Object.hasOwn(business?.conditionFields ?? {}, key) ||
      Object.hasOwn(business?.detailFields ?? {}, key)
    )
      return { message: '变量编码与单据字段或其他变量重复：' + key };
    if (variable.source && business?.conditionFields[variable.source] !== variable.type)
      return { message: '变量来源与类型不匹配：' + key };
    if (variable.type === 'NUMBER' && variable.defaultValue && !isDecimal(variable.defaultValue))
      return { message: '数值变量的默认值无效：' + key };
    keys.add(key);
  }
  const fields = business ? availableFields(business, draft.model) : undefined;
  const details = availableDetails(business);
  const participantKeys = new Set(
    participantVariables(draft.model).map((variable) => variable.key),
  );
  const noticeKeys = new Set(noticeVariables(draft.model).map((variable) => variable.key));
  if (nodes.length > 200 || edges.length > 600)
    return { message: '流程最多支持200个节点、600条连线' };
  const starts = nodes.filter((node) => node.type === 'start');
  if (starts.length !== 1 || !nodes.some((node) => node.type === 'end'))
    return { message: '流程需要一个开始节点和至少一个结束节点' };
  const ids = new Set(nodes.map((node) => node.id));
  for (const edge of edges) {
    if (!ids.has(edge.source) || !ids.has(edge.target) || edge.source === edge.target)
      return { id: edge.id, message: '请检查连线端点' };
    if (edge.isDefault && edge.condition) return { id: edge.id, message: '缺省线不能设置条件' };
    const error = conditionError(edge.condition, fields, details);
    if (error) return { id: edge.id, message: error };
  }
  for (const node of nodes) {
    const id = node.id;
    if (!node.name.trim()) return { id, message: '请填写节点名称' };
    if (node.type === 'message' || node.type === 'approval' || node.type === 'manual') {
      const message = noticeError(node, noticeKeys);
      if (message) return { id, message };
    }
    if (node.type === 'script' && (!node.script?.trim() || node.script.length > 8192))
      return { id, message: '请填写脚本，最多8192个字符' };
    if (node.output && !keys.has(node.output)) return { id, message: '请选择已声明的输出变量' };
    if (
      node.type === 'script' &&
      node.service &&
      node.output &&
      !draft.model.variables?.some(
        (variable) => variable.key === node.output && variable.type === 'TEXT',
      )
    )
      return { id, message: '调用业务服务的脚本只能输出到文本变量' };
    if (node.participantVariable && !participantKeys.has(node.participantVariable))
      return { id, message: '人员变量必须是无单据来源且不由人工节点或业务服务写入的文本变量' };
    const service = selectedService(business, node.service);
    const bindingError = serviceError(draft.model, node, service, business);
    if (bindingError) return { id, message: bindingError };
    if (service?.writes) writes.set(id, service.key);
    const incoming = edges.filter((edge) => edge.target === id);
    const outgoing = edges.filter((edge) => edge.source === id);
    if (
      (node.type === 'start') !== (incoming.length === 0) ||
      (node.type === 'end') !== (outgoing.length === 0)
    )
      return { id, message: '请检查“' + node.name + '”的输入和输出连线' };
    if (
      ['approval', 'manual'].includes(node.type) &&
      !node.userIds?.length &&
      !node.roleIds?.length &&
      !node.participantVariable &&
      !node.leaders
    )
      return { id, message: '请为“' + node.name + '”选择办理人' };
    if (
      node.mode === 'RATIO' &&
      (!node.numerator || !node.denominator || node.numerator > node.denominator)
    )
      return { id, message: '请设置正确的会审通过比例' };
    if (outgoing.filter((edge) => edge.isDefault).length > 1)
      return { id, message: '同一节点最多一条缺省线' };
    const priorities = new Set<number>();
    for (const edge of outgoing.filter((edge) => !edge.isDefault)) {
      if (outgoing.length > 1 && !edge.condition?.rules.length)
        return { id: edge.id, message: '多条出线需设置条件或指定缺省线' };
      if (priorities.has(edge.priority))
        return { id: edge.id, message: '同一节点的条件线优先级不可重复' };
      priorities.add(edge.priority);
    }
  }
  // 审批状态按路径区分，写入服务按后继节点汇总。互斥分支可以执行同一服务，汇合后不能再次写入。
  const visiting = new Set<string>();
  const visited = new Set<string>();
  const downstream = new Map<string, Set<string>>();
  const visit = (
    node: FlowNode,
    approved: boolean,
  ): { message: string; id: string } | undefined => {
    const id = node.id;
    const key = JSON.stringify([id, approved]);
    if (visiting.has(id)) return { id, message: '流程不允许形成循环' };
    if (visited.has(key)) return;
    visiting.add(id);
    const write = writes.get(id);
    if (write && !approved) return { id, message: '写入类业务服务必须在审批通过后执行' };
    if (node.type === 'end' && !approved) return { id, message: '每条成功路径都必须经过审批' };
    const reachable = new Set<string>();
    for (const edge of edges.filter((candidate) => candidate.source === id)) {
      const error = visit(
        nodes.find((candidate) => candidate.id === edge.target)!,
        approved || node.type === 'approval',
      );
      if (error) return error;
      for (const service of downstream.get(edge.target)!) reachable.add(service);
    }
    if (write && reachable.has(write)) return { id, message: '同一路径不能重复调用同一写入服务' };
    if (write) reachable.add(write);
    downstream.set(id, reachable);
    visiting.delete(id);
    visited.add(key);
  };
  const error = visit(starts[0]!, false);
  if (error) return error;
  const unreachable = nodes.find((node) => !downstream.has(node.id));
  if (unreachable) return { id: unreachable.id, message: '存在无法从开始节点到达的节点' };
}
export function removeCell(model: FlowModel, id: string): FlowModel {
  return {
    ...model,
    nodes: model.nodes.filter((node) => node.id !== id),
    edges: model.edges.filter((edge) => ![edge.id, edge.source, edge.target].includes(id)),
  };
}

// 用业务标识匹配版本，列出变更类别，不在摘要中输出脚本正文、变量值或人员名单。
function versionEntries(model: FlowModel) {
  const entries = new Map<string, { title: string; values: Record<string, unknown> }>();
  const name = (id: string) => model.nodes.find((item) => item.id === id)?.name ?? id;
  for (const node of model.nodes) {
    entries.set('node:' + node.id, {
      title: '节点「' + node.name + '」',
      values: {
        名称: node.name,
        类型: node.type,
        位置: [node.x, node.y],
        人员: [node.leaders, node.userIds, node.roleIds, node.participantVariable],
        审批方式: [node.mode, node.numerator, node.denominator],
        消息: [node.message, !!node.messageTemplate],
        进入通知: [node.enterMessage, !!node.enterMessageTemplate],
        离开通知: [node.leaveMessage, !!node.leaveMessageTemplate],
        脚本: node.script,
        服务: node.service,
        输入参数: node.serviceInputs,
        输出参数: node.serviceOutput,
        输出: node.output,
      },
    });
  }
  for (const edge of model.edges) {
    entries.set('edge:' + edge.id, {
      title: '连线「' + (edge.label || name(edge.source) + ' → ' + name(edge.target)) + '」',
      values: {
        文字: edge.label,
        起止节点: [edge.source, edge.target],
        走线: [edge.sourcePort, edge.targetPort, edge.vertices ?? []],
        条件: edge.condition,
        优先级: edge.priority,
        缺省标志: edge.isDefault,
      },
    });
  }
  for (const variable of model.variables ?? []) {
    entries.set('variable:' + variable.key, {
      title: '变量「' + (variable.name || variable.key) + '」',
      values: {
        名称: variable.name,
        类型: variable.type,
        取值来源: variable.source,
        默认值: variable.defaultValue,
        可用于通知: !!variable.allowNotice,
      },
    });
  }
  return entries;
}
export function versionChanges(released: FlowModel, draft: FlowModel): string[] {
  const previous = versionEntries(released);
  const changes: string[] = [];
  for (const [key, current] of versionEntries(draft)) {
    const origin = previous.get(key);
    if (!origin) {
      changes.push('新增' + current.title);
      continue;
    }
    previous.delete(key);
    const fields = Object.keys(current.values).filter(
      (field) => JSON.stringify(current.values[field]) !== JSON.stringify(origin.values[field]),
    );
    if (fields.length) changes.push('修改' + current.title + '的' + fields.join('、'));
  }
  for (const item of previous.values()) changes.push('删除' + item.title);
  return changes;
}
