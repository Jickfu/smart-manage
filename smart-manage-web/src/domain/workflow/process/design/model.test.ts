import { describe, expect, it } from 'vitest';
import {
  checkDraft,
  draftModel,
  conditionError,
  createEdge,
  createNode,
  hasAutomation,
  newDraft,
  noticeVariables,
  outputVariables,
  parseCondition,
  parseModel,
  participantVariables,
  previewCondition,
  removeCell,
  versionChanges,
} from './model';
import type { Business, Condition } from './types';
import { expenseService, intervalService, leave, travel } from './__fixtures__/business';

const business: Business = {
  ...leave,
  conditionFields: { days: 'NUMBER', reason: 'TEXT' },
};

function approved() {
  const draft = newDraft();
  draft.code = 'demo';
  draft.businessType = business.key;
  draft.name = business.name;
  draft.model.nodes[1]!.leaders = true;
  return draft;
}

describe('流程编辑模型', () => {
  it('载入发布版本保留参数并去除服务端固定的版本，不改写历史快照', () => {
    const { model } = approved();
    model.approvalViewKey = 'approval:publishedBill';
    model.businessRevision = '3';
    model.nodes.push({
      ...createNode('service', { x: 240, y: 90 }),
      service: expenseService.key,
      serviceRevision: '2',
      serviceInputs: { travelId: { variable: 'billId' } },
      serviceOutput: 'expenseId',
    });
    const draft = draftModel(model);
    expect(draft).not.toHaveProperty('approvalViewKey');
    expect(draft).not.toHaveProperty('businessRevision');
    expect(draft.nodes.at(-1)).not.toHaveProperty('serviceRevision');
    expect(draft.nodes.at(-1)?.serviceInputs).toEqual({ travelId: { variable: 'billId' } });
    expect(model.businessRevision).toBe('3');
    expect(model.approvalViewKey).toBe('approval:publishedBill');
    expect(model.nodes.at(-1)?.serviceRevision).toBe('2');
  });
  it('仅载入后端已升级的当前版本，拒绝原始首版、无版本及未知版本', () => {
    const { model } = approved();
    expect(model.schemaVersion).toBe(2);
    const original = JSON.stringify(model);
    const loaded = parseModel(original)!;
    expect(loaded).toEqual(model);
    expect(versionChanges(loaded, model)).toEqual([]);
    expect(parseModel(JSON.stringify(loaded))?.schemaVersion).toBe(2);
    for (const schemaVersion of [undefined, null, false, true, 0, 1, 1.5, 3, '2', {}, []]) {
      expect(parseModel(JSON.stringify({ ...model, schemaVersion }))).toBeNull();
    }
  });
  it('根条件和明细过滤允许单个判断，回读后仍可在条件编辑器中维护', () => {
    const simple = { field: 'days', operator: 'GT', value: '3' };
    const condition = parseCondition(JSON.stringify(simple));
    expect(condition).toEqual({ logic: 'AND', rules: [simple] });
    expect(previewCondition(condition)).toBe('days 大于 3');
    const zero = parseCondition(JSON.stringify({ ...simple, value: 0 }));
    expect(previewCondition(zero)).toBe('days 大于 0');
    expect(conditionError(zero)).toBeUndefined();
    const { model } = approved();
    const detail = { collection: 'entries', aggregate: 'ANY', filter: simple };
    const copy = parseModel(
      JSON.stringify({ ...model, edges: [{ ...model.edges[0], condition: detail }] }),
    );
    expect(copy?.edges[0]?.condition).toEqual({
      logic: 'AND',
      rules: [{ ...detail, filter: condition }],
    });
  });
  it('节点与连线共用画布标识，必须唯一，折点必须能定位', () => {
    const { model } = approved();
    const edge = model.edges[0]!;
    const parse = (change: object) =>
      parseModel(
        JSON.stringify({
          ...model,
          edges: [{ ...edge, ...change }, model.edges[1]],
        }),
      );
    expect(parse({ id: model.nodes[0]!.id })).toBeNull();
    expect(parse({ id: model.edges[1]!.id })).toBeNull();
    expect(parse({ vertices: [{ x: 30 }] })).toBeNull();
    const imported = parse({ priority: undefined })!;
    expect(createEdge(imported, edge.source, edge.target).priority).toBe(1);
  });
  it('三种入口节点可回读，标签、折点和条件不互相覆盖', () => {
    const draft = approved();
    const line = draft.model.edges[1]!;
    line.label = '其他';
    line.vertices = [{ x: 40, y: 50 }];
    line.condition = { logic: 'AND', rules: [{ field: 'days', operator: 'GT', value: '3' }] };
    const copy = parseModel(JSON.stringify(draft.model))!;
    expect(copy).toEqual(draft.model);
    expect(copy.edges[1]?.isDefault).toBe(false);
    expect(checkDraft(draft)).toBeUndefined();
  });
  it('条件线必须有独立优先级，默认线独立于名称', () => {
    const draft = approved();
    const first = draft.model.edges[1]!;
    const second = createEdge(draft.model, first.source, first.target);
    draft.model.edges.push(second);
    expect(checkDraft(draft)?.id).toBe(first.id);
    first.condition = { logic: 'AND', rules: [{ field: 'days', operator: 'GT', value: '3' }] };
    second.condition = { logic: 'AND', rules: [{ field: 'days', operator: 'LE', value: '3' }] };
    second.priority = first.priority;
    expect(checkDraft(draft)?.message).toContain('优先级');
    second.condition = undefined;
    second.isDefault = true;
    expect(checkDraft(draft)).toBeUndefined();
    first.isDefault = true;
    expect(checkDraft(draft)?.message).toContain('缺省');
  });
  it('任意成功路径都需要审批，合流不能掩盖绕过审批的路线', () => {
    const draft = approved();
    const first = draft.model.edges[0]!;
    first.isDefault = true;
    const bypass = createEdge(draft.model, first.source, draft.model.nodes[2]!.id);
    bypass.condition = { logic: 'AND', rules: [{ field: 'days', operator: 'EQ', value: '1' }] };
    draft.model.edges.push(bypass);
    expect(checkDraft(draft)?.message).toContain('审批');
  });
  it('会审是单个审批节点，比例不因人数增加变为小数门槛', () => {
    const draft = approved();
    const node = draft.model.nodes[1]!;
    const joint = createNode('joint', node);
    expect(joint.type).toBe('approval');
    expect(joint.mode).toBe('ALL');
    Object.assign(node, {
      leaders: false,
      userIds: ['1', '2', '3'],
      mode: 'RATIO',
      numerator: 2,
      denominator: 3,
    });
    expect(checkDraft(draft)).toBeUndefined();
    node.numerator = 4;
    expect(checkDraft(draft)?.id).toBe(node.id);
  });
  it('删除节点清理相关连线，原始模型仍可用于撤销', () => {
    const { model } = approved();
    const result = removeCell(model, model.nodes[1]!.id);
    expect(result.edges).toEqual([]);
    expect(model.edges).toHaveLength(2);
    expect(result.nodes).toHaveLength(2);
  });
  it('精确预览分组、空值与变量比较', () => {
    const input: Condition = {
      logic: 'AND',
      rules: [
        { field: 'days', operator: 'GT', valueField: 'limit' },
        {
          logic: 'OR',
          rules: [
            { field: 'memo', operator: 'EMPTY' },
            { field: 'memo', operator: 'EQ', value: '外出' },
          ],
        },
      ],
    };
    expect(previewCondition(input)).toBe('days 大于 limit 且 (memo 为空 或 memo 等于 “外出”)');
    expect(conditionError(input)).toBeUndefined();
    input.rules.push({ logic: 'OR', rules: [] });
    expect(conditionError(input)).toBeDefined();
  });
  it('出差申请可不生成报销，私有服务核对提供方和参数，不能在审批前执行', () => {
    const draft = approved();
    draft.businessType = travel.key;
    const provider = {
      ...travel,
      conditionFields: business.conditionFields,
      services: [expenseService],
    };
    expect(checkDraft(draft, provider)).toBeUndefined();
    const service = createNode('service', { x: 250, y: 90 });
    const line = draft.model.edges[1]!;
    draft.model.nodes.push(service);
    draft.model.edges.push(createEdge(draft.model, service.id, line.target));
    line.target = service.id;
    expect(checkDraft(draft, provider)?.message).toContain('授权的服务');
    service.service = 'unknown';
    expect(checkDraft(draft, provider)?.message).toContain('授权的服务');
    service.service = 'createExpense';
    expect(checkDraft(draft, provider)?.message).toContain('重新选择');
    service.service = expenseService.key;
    expect(checkDraft(draft, { ...business, services: [expenseService] })?.message).toContain(
      '授权的服务',
    );
    expect(checkDraft(draft, provider)?.message).toContain('出差申请 ID');
    service.serviceInputs = { travelId: { value: '9876543210123456789' } };
    expect(checkDraft(draft, provider)?.message).toContain('报销单 ID');
    draft.model.variables = [{ key: 'receipt', name: '报销单', type: 'TEXT' }];
    service.serviceOutput = 'receipt';
    expect(participantVariables(draft.model)).toEqual([]);
    expect(checkDraft(draft, provider)).toBeUndefined();
    service.serviceInputs = { travelId: { variable: 'billId' } };
    expect(checkDraft(draft, provider)?.message).toContain('同类型');
    provider.conditionFields = { ...provider.conditionFields, billId: 'TEXT' };
    expect(checkDraft(draft, provider)).toBeUndefined();
    service.serviceOutput = 'billId';
    expect(checkDraft(draft, provider)?.message).toContain('输出变量');
    service.serviceOutput = 'receipt';
    service.serviceInputs = { travelId: { variable: 'days' } };
    expect(checkDraft(draft, provider)?.message).toContain('同类型');
    service.serviceInputs = { travelId: { variable: 'billId' } };
    draft.model.edges.at(-1)!.condition = {
      logic: 'AND',
      rules: [{ field: 'days', operator: 'LT', value: '2' }],
    };
    expect(checkDraft(draft, provider)).toBeUndefined();
    draft.model.edges[0]!.target = service.id;
    draft.model.edges.at(-1)!.target = draft.model.nodes[1]!.id;
    line.target = draft.model.nodes[2]!.id;
    expect(checkDraft(draft, provider)?.message).toContain('审批通过后');
  });
  it('公开计算可在审批前执行，入参可混用固定值和流程变量，出参按类型参与后续分支', () => {
    const draft = approved();
    const provider = { ...business, services: [intervalService] };
    const { model } = draft;
    model.variables = [
      { key: 'departureDate', name: '出发日期', type: 'TEXT' },
      { key: 'count', name: '计算天数', type: 'NUMBER' },
    ];
    const node = createNode('service', { x: 0, y: 0 });
    node.service = intervalService.key;
    node.serviceInputs = {
      startDate: { variable: 'departureDate' },
      endDate: { value: '2026-12-20' },
    };
    node.serviceOutput = 'count';
    model.nodes.push(node);
    const first = model.edges[0]!;
    const branch = createEdge(model, node.id, first.target);
    first.target = node.id;
    branch.condition = { logic: 'AND', rules: [{ field: 'count', operator: 'GT', value: '2' }] };
    model.edges.push(branch);
    expect(checkDraft(draft, provider)).toBeUndefined();
    const copy = parseModel(JSON.stringify(model))!;
    expect(copy.nodes.at(-1)).toEqual(node);
    node.serviceInputs.startDate = { variable: 'count' };
    expect(checkDraft(draft, provider)?.message).toContain('同类型');
    node.serviceInputs.startDate = { value: ' ' };
    expect(checkDraft(draft, provider)?.message).toContain('开始日期');
    node.serviceInputs.startDate = { variable: 'departureDate' };
    node.serviceOutput = 'departureDate';
    expect(checkDraft(draft, provider)?.message).toContain('同类型');
    expect(versionChanges(copy, model).join()).toContain('输出参数');
    node.serviceInputs.endDate = { value: '敏感日期' };
    expect(versionChanges(copy, model).join()).toContain('输入参数');
    expect(versionChanges(copy, model).join()).not.toContain('敏感日期');
  });
  it('互斥分支可分别生成报销，合流后不可再次生成', () => {
    const draft = approved();
    draft.businessType = travel.key;
    const { model } = draft;
    const provider = {
      ...travel,
      conditionFields: business.conditionFields,
      services: [expenseService],
    };
    model.variables = [{ key: 'receipt', name: '报销单', type: 'TEXT' }];
    const write = () => ({
      ...createNode('service', { x: 0, y: 0 }),
      service: expenseService.key,
      serviceInputs: { travelId: { value: '9' } },
      serviceOutput: 'receipt',
    });
    const left = write(),
      right = write();
    const split = model.edges[1]!;
    const end = split.target;
    split.target = left.id;
    split.condition = { logic: 'AND', rules: [{ field: 'days', operator: 'GT', value: '2' }] };
    const join = createNode('gateway', { x: 0, y: 0 });
    model.nodes.push(left, right, join);
    model.edges.push(
      { ...createEdge(model, split.source, right.id), isDefault: true },
      createEdge(model, left.id, join.id),
      createEdge(model, right.id, join.id),
      createEdge(model, join.id, end),
    );
    expect(checkDraft(draft, provider)).toBeUndefined();
    Object.assign(join, { ...write(), id: join.id });
    expect(checkDraft(draft, provider)?.message).toContain('重复调用同一写入服务');
  });
  it('调用业务服务必须返回 true，仅可将结果输出到文本变量', () => {
    const draft = approved();
    const { model } = draft;
    const provider = { ...business, services: [intervalService] };
    const script = createNode('script', { x: 200, y: 90 });
    script.script = 'return true;';
    model.variables = [
      { key: 'amount', name: '金额', type: 'NUMBER' },
      { key: 'receipt', name: '回执', type: 'TEXT' },
    ];
    model.nodes.push(script);
    const line = model.edges[1]!;
    model.edges.push(createEdge(model, script.id, line.target));
    line.target = script.id;
    expect(outputVariables(model, script)).toHaveLength(2);
    script.service = intervalService.key;
    script.serviceInputs = { startDate: { value: '2026-12-19' }, endDate: { value: '2026-12-21' } };
    script.serviceOutput = 'amount';
    expect(outputVariables(model, script).map((item) => item.key)).toEqual(['receipt']);
    expect(checkDraft(draft, provider)).toBeUndefined();
    script.output = 'receipt';
    expect(checkDraft(draft, provider)).toBeUndefined();
    script.serviceOutput = 'receipt';
    expect(checkDraft(draft, provider)?.message).toContain('不能相同');
    script.serviceOutput = 'amount';
    script.serviceInputs.startDate = { variable: 'receipt' };
    expect(outputVariables(model, script)).toEqual([]);
    expect(checkDraft(draft, provider)?.message).toContain('本节点的脚本输出');
    script.output = 'amount';
    expect(checkDraft(draft, provider)).toMatchObject({
      id: script.id,
      message: expect.stringContaining('文本变量'),
    });
  });
  it('流程变量从同类型单据字段取值，输出和人员引用的变量重命名后可定位错误', () => {
    const draft = approved();
    const variable = {
      key: 'days',
      name: '审批天数',
      type: 'NUMBER' as const,
      source: 'days',
      defaultValue: '3',
    };
    draft.model.variables = [variable];
    expect(checkDraft(draft, business)?.message).toContain('重复');
    variable.key = 'approvalDays';
    expect(checkDraft(draft, business)).toBeUndefined();
    variable.source = 'reason';
    expect(checkDraft(draft, business)?.message).toContain('类型');
    variable.source = 'days';
    variable.defaultValue = '一';
    expect(checkDraft(draft, business)?.message).toContain('默认值');
    variable.defaultValue = '3';
    const approval = draft.model.nodes[1]!;
    approval.participantVariable = 'invalid';
    expect(checkDraft(draft, business)?.id).toBe(approval.id);
    approval.participantVariable = undefined;
    const script = createNode('script', { x: 200, y: 90 });
    draft.model.nodes.push(script);
    expect(checkDraft(draft, business)?.message).toContain('脚本');
    script.script = 'return 1;';
    script.output = 'days';
    expect(checkDraft(draft, business)?.message).toContain('输出变量');
  });
  it('按字段类型校验条件的比较方式、变量引用和十进制常量', () => {
    const draft = approved();
    const line = draft.model.edges[1]!;
    line.condition = { logic: 'AND', rules: [{ field: 'days', operator: 'GT', value: '1e3' }] };
    expect(checkDraft(draft, business)?.message).toContain('十进制');
    line.condition.rules = [{ field: 'days', operator: 'GT', valueField: 'reason' }];
    expect(checkDraft(draft, business)?.message).toContain('同类型');
    line.condition.rules = [{ field: 'reason', operator: 'GT', value: '测试' }];
    expect(checkDraft(draft, business)?.message).toContain('文本');
    line.condition.rules = [{ field: 'invalid', operator: 'EMPTY' }];
    expect(checkDraft(draft, business)?.id).toBe(line.id);
    line.condition.rules = [{ field: 'days', operator: 'GT', value: '2.50' }];
    expect(checkDraft(draft, business)).toBeUndefined();
  });
  it('不把端点缺失的存量数据交给画布', () => {
    const draft = approved();
    draft.model.edges[0]!.target = 'missing';
    expect(parseModel(JSON.stringify(draft.model))).toBeNull();
  });
  it.each(['approval', 'manual', 'message'] as const)(
    '%s 选择的人员变量不能来自单据输入或人工节点输出',
    (type) => {
      const draft = approved();
      const { model } = draft;
      const node = model.nodes[1]!;
      Object.assign(node, { type, message: '申请已提交', participantVariable: 'reviewers' });
      model.variables = [
        { key: 'reviewers', name: '审批人员', type: 'TEXT', defaultValue: '201,202' },
        { key: 'document', name: '单据传入', type: 'TEXT', source: 'reason' },
        { key: 'number', name: '数值', type: 'NUMBER' },
        { key: 'opinion', name: '意见', type: 'TEXT' },
      ];
      const manual = createNode('manual', { x: 220, y: 300 });
      const script = createNode('script', { x: 400, y: 300 });
      script.output = 'reviewers';
      manual.output = 'opinion';
      model.nodes.push(manual, script);
      expect(participantVariables(model).map((item) => item.key)).toEqual(['reviewers']);
      expect(outputVariables(model, manual).some((item) => item.key === 'reviewers')).toBe(false);
      expect(outputVariables(model, script).some((item) => item.key === 'reviewers')).toBe(true);
      for (const invalid of ['reason', 'document', 'opinion', 'number']) {
        node.participantVariable = invalid;
        expect(checkDraft(draft, business)).toMatchObject({
          id: node.id,
          message: expect.stringContaining('人员变量'),
        });
      }
      node.participantVariable = 'reviewers';
      manual.output = 'reviewers';
      expect(checkDraft(draft, business)?.id).toBe(node.id);
    },
  );
  it('按标识对比版本并隐藏脚本和变量原值', () => {
    const { model } = approved();
    const script = createNode('script', { x: 0, y: 0 });
    script.script = 'return 100;';
    model.nodes.push(script);
    model.variables = [{ key: 'amount', name: '金额', type: 'NUMBER', defaultValue: '1' }];
    const copy = structuredClone(model);
    copy.nodes.reverse();
    expect(versionChanges(model, copy)).toEqual([]);
    copy.nodes[0]!.script = 'return 200;';
    copy.variables![0]!.defaultValue = '2';
    copy.edges.pop();
    expect(versionChanges(model, copy)).toEqual([
      '修改节点「脚本」的脚本',
      '修改变量「金额」的默认值',
      '删除连线「审批 → 结束」',
    ]);
  });
  it('消息模板按通知权限筛选流程变量，拒绝人员、单据、明细和表达式，纯文本保持原样', () => {
    const draft = approved();
    const { model } = draft;
    model.variables = [
      { key: 'count', name: '天数', type: 'NUMBER', source: 'days', allowNotice: true },
      { key: 'privateValue', name: '内部说明', type: 'TEXT' },
      { key: 'person', name: '审批人', type: 'TEXT', allowNotice: true },
    ];
    const node = model.nodes[1]!;
    node.participantVariable = 'person';
    node.enterMessage = '请假 ${count} 天';
    node.leaveMessage = '${days}';
    const original = structuredClone(model);
    expect(hasAutomation(model)).toBe(false);
    expect(checkDraft(draft, business)).toBeUndefined();
    expect(noticeVariables(model).map((variable) => variable.key)).toEqual(['count']);
    node.enterMessageTemplate = true;
    expect(hasAutomation(model)).toBe(true);
    expect(checkDraft(draft, business)).toBeUndefined();
    expect(versionChanges(original, model)).toEqual(['修改节点「审批」的进入通知']);
    node.leaveMessageTemplate = true;
    for (const content of [
      '${days}',
      '${privateValue}',
      '${person}',
      '${entries[0]}',
      '${count+1}',
      '${count',
      '${}',
      '${${count}}',
    ]) {
      node.leaveMessage = content;
      expect(checkDraft(draft, business)?.id).toBe(node.id);
    }
    node.leaveMessage = '${count}${count}';
    expect(checkDraft(draft, business)).toBeUndefined();
    model.variables[0]!.allowNotice = false;
    expect(checkDraft(draft, business)?.id).toBe(node.id);
    expect(versionChanges(original, model)).toContain('修改变量「天数」的可用于通知');
  });
});
